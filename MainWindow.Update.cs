namespace GhostMic;

public partial class MainWindow
{
    private bool updating;
    private string? stagedUpdate;
    private Version? stagedVersion;
    private async Task CheckUpdate(bool manual)
    {
        if(updating || IsDisposed) return;
        updating=true;
        try
        {
            if(stagedUpdate==null)
            {
                var release=await ReleaseUpdater.FindAsync();
                if(IsDisposed) return;
                if(release==null) { if(manual) MessageBox.Show(this,"Ghost Mic is up to date.","Updates"); return; }
                stagedUpdate=await ReleaseUpdater.StageAsync(release);
                stagedVersion=release.Version;
            }
            if(IsDisposed) return;
            if(engine.Running)
            {
                tray.ShowBalloonTip(5000,"Ghost Mic update ready","Stop your microphone, then choose Check for updates in the tray.",ToolTipIcon.Info);
                return;
            }
            if(MessageBox.Show(this,$"Ghost Mic {stagedVersion} is downloaded and verified. Install and restart now?","Ghost Mic update",MessageBoxButtons.YesNo,MessageBoxIcon.Information)!=DialogResult.Yes) return;
            if(engine.Running) return;
            ReleaseUpdater.Install(stagedUpdate!,!Visible);
            quitting=true; Close();
        }
        catch(Exception e) { if(manual && !IsDisposed) MessageBox.Show(this,e.Message,"Update failed",MessageBoxButtons.OK,MessageBoxIcon.Warning); }
        finally { updating=false; }
    }
}
