using System.Diagnostics;
using System.IO.Compression;
using System.Reflection;
using System.Security.Cryptography;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace GhostMic;

internal static class ReleaseUpdater
{
    private const string Api = "https://api.github.com/repos/Cryosimorgh/ghost-mic/releases?per_page=30";
    private const string Asset = "GhostMic-win-x64.zip";
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromMinutes(3) };
    internal sealed record Release(Version Version, string Url, string Digest);
    static ReleaseUpdater() { Http.DefaultRequestHeaders.UserAgent.ParseAdd("GhostMic-Updater/1"); }
    internal static Version Current => typeof(ReleaseUpdater).Assembly.GetName().Version ?? new Version(0,0,0);
    internal static async Task<Release?> FindAsync()
    {
        using var json = JsonDocument.Parse(await Http.GetStringAsync(Api));
        Release? best = null;
        foreach(var r in json.RootElement.EnumerateArray())
        {
            if(r.GetProperty("draft").GetBoolean() || r.GetProperty("prerelease").GetBoolean()) continue;
            string tag = r.GetProperty("tag_name").GetString() ?? "";
            if(!Regex.IsMatch(tag, @"^v\d+\.\d+\.\d+$") || !Version.TryParse(tag[1..]+".0", out var version) || version<=Current) continue;
            foreach(var a in r.GetProperty("assets").EnumerateArray())
            {
                if(a.GetProperty("name").GetString()!=Asset) continue;
                string url=a.GetProperty("browser_download_url").GetString() ?? "";
                string digest=a.TryGetProperty("digest",out var d)?d.GetString()??"":"";
                if(url != $"https://github.com/Cryosimorgh/ghost-mic/releases/download/{tag}/{Asset}" || !Regex.IsMatch(digest,@"^sha256:[a-fA-F0-9]{64}$")) continue;
                if(best==null || version>best.Version) best=new(version,url,digest[7..]);
            }
        }
        return best;
    }
    internal static async Task<string> StageAsync(Release release)
    {
        string stage=Path.Combine(Path.GetTempPath(),"GhostMic-update-"+Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(stage);
        try
        {
            string zip=Path.Combine(stage,"release.zip");
            using(var response=await Http.GetAsync(release.Url,HttpCompletionOption.ResponseHeadersRead))
            {
                response.EnsureSuccessStatusCode();
                await using var source=await response.Content.ReadAsStreamAsync();
                await using var dest=File.Create(zip);
                byte[] buffer=new byte[65536]; long total=0; int n;
                while((n=await source.ReadAsync(buffer))>0) { total+=n; if(total>150_000_000) throw new IOException("Update too large"); await dest.WriteAsync(buffer.AsMemory(0,n)); }
            }
            using(var f=File.OpenRead(zip)) if(!Convert.ToHexString(await SHA256.HashDataAsync(f)).Equals(release.Digest,StringComparison.OrdinalIgnoreCase)) throw new IOException("Update digest mismatch");
            string payload=Path.Combine(stage,"payload"); Directory.CreateDirectory(payload);
            using(var archive=ZipFile.OpenRead(zip))
            {
                long total=0;
                foreach(var entry in archive.Entries)
                {
                    string name=entry.FullName;
                    bool allowed=name is "GhostMic.exe" or "GhostMic.dll" or "GhostMic.deps.json" or "GhostMic.runtimeconfig.json" or "Setup-Cable.ps1" or "README.md" or "NAudio-LICENSE.txt" || Regex.IsMatch(name,@"^NAudio[A-Za-z0-9.]*\.dll$");
                    if(!allowed || entry.Length<0 || (total+=entry.Length)>200_000_000) throw new IOException("Unexpected update archive entry");
                    entry.ExtractToFile(Path.Combine(payload,name),false);
                }
            }
            foreach(string name in new[]{"GhostMic.exe","GhostMic.dll","GhostMic.deps.json","GhostMic.runtimeconfig.json"})
                if(!File.Exists(Path.Combine(payload,name))) throw new IOException("Incomplete update package");
            if(AssemblyName.GetAssemblyName(Path.Combine(payload,"GhostMic.dll")).Version!=release.Version) throw new IOException("Release version mismatch");
            return stage;
        }
        catch { Directory.Delete(stage,true); throw; }
    }
    internal static void Install(string stage, bool restartTray)
    {
        // Run only after user confirmation; wait until current process releases its files.
        string script=Path.Combine(stage,"apply.ps1");
        File.WriteAllText(script, """
param([int]$OldPid,[string]$Target,[string]$Stage,[string]$Mode)
$ErrorActionPreference='Stop'
$backup=Join-Path $Stage 'backup'
$payload=Join-Path $Stage 'payload'
$log=Join-Path $Stage 'update.log'
$files=@(Get-ChildItem -LiteralPath $payload -File)
$changed=@()
try {
    $p=Get-Process -Id $OldPid -ErrorAction SilentlyContinue
    if($p -and -not $p.WaitForExit(30000)){ throw 'Ghost Mic did not exit' }
    New-Item -ItemType Directory -Path $backup -Force | Out-Null
    foreach($f in $files) {
        $dst=Join-Path $Target $f.Name
        if(Test-Path -LiteralPath $dst){ Copy-Item -LiteralPath $dst -Destination $backup }
    }
    foreach($f in $files) {
        $changed+= $f.Name
        Copy-Item -LiteralPath $f.FullName -Destination (Join-Path $Target $f.Name) -Force
    }
    if($Mode -eq 'tray'){ Start-Process -FilePath (Join-Path $Target 'GhostMic.exe') -ArgumentList '--tray' -WorkingDirectory $Target }
    else { Start-Process -FilePath (Join-Path $Target 'GhostMic.exe') -WorkingDirectory $Target }
    'Update installed' | Set-Content -LiteralPath $log
} catch {
    $_ | Out-String | Set-Content -LiteralPath $log
    foreach($name in $changed) {
        $old=Join-Path $backup $name
        $dst=Join-Path $Target $name
        if(Test-Path -LiteralPath $old){ Copy-Item -LiteralPath $old -Destination $dst -Force -ErrorAction Continue }
        else { Remove-Item -LiteralPath $dst -Force -ErrorAction Continue }
    }
    if($changed.Count -gt 0){ Start-Process -FilePath (Join-Path $Target 'GhostMic.exe') -WorkingDirectory $Target }
    exit 1
}
""");
        var psi=new ProcessStartInfo(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.System),"WindowsPowerShell","v1.0","powershell.exe")) { UseShellExecute=false,CreateNoWindow=true };
        foreach(string a in new[]{"-NoProfile","-NonInteractive","-ExecutionPolicy","Bypass","-File",script,"-OldPid",Environment.ProcessId.ToString(),"-Target",AppContext.BaseDirectory.TrimEnd(Path.DirectorySeparatorChar),"-Stage",stage,"-Mode",restartTray?"tray":"window"}) psi.ArgumentList.Add(a);
        using var p=Process.Start(psi) ?? throw new IOException("Could not start update installer");
    }
}
