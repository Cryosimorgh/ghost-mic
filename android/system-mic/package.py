"""Build an opt-in Magisk overlay for one device's original legacy effects XML."""
import argparse, hashlib, pathlib, subprocess, tempfile, zipfile
import xml.etree.ElementTree as ET
UUID="e8ab05a1-5b35-46a6-81f8-e9f7d6adb201"
NAME="ghostmic_system"
def patch(xml):
    root=ET.fromstring(xml)
    ns=root.tag.partition("}")[0]+"}" if root.tag.startswith("{") else ""
    if root.tag!=ns+"audio_effects_conf": raise ValueError("Not legacy audio_effects.xml")
    if ns: ET.register_namespace("",ns[1:-1])
    def one(parent,tag):
        matches=parent.findall(ns+tag)
        if len(matches)>1: raise ValueError("Duplicate "+tag)
        return matches[0] if matches else ET.SubElement(parent,ns+tag)
    libs=one(root,"libraries"); effects=one(root,"effects"); pre=one(root,"preprocess")
    if any(e.get("name")==NAME or e.get("uuid")==UUID for e in root.iter()):
        raise ValueError("Ghost Mic already present; use original unmodified XML")
    ET.SubElement(libs,ns+"library",name=NAME,path="libghostmic_system.so")
    ET.SubElement(effects,ns+"effect",name=NAME,library=NAME,uuid=UUID)
    for source in ("mic","voice_communication","camcorder"):
        matches=[e for e in pre.findall(ns+"stream") if e.get("type")==source]
        if len(matches)>1: raise ValueError("Duplicate stream "+source)
        stream=matches[0] if matches else ET.SubElement(pre,ns+"stream",type=source)
        ET.SubElement(stream,ns+"apply",effect=NAME)
    return ET.tostring(root,encoding="utf-8",xml_declaration=True)
def main():
    p=argparse.ArgumentParser()
    p.add_argument("--xml",type=pathlib.Path,required=True)
    p.add_argument("--ndk",type=pathlib.Path,required=True)
    p.add_argument("--out",type=pathlib.Path,required=True)
    a=p.parse_args()
    here=pathlib.Path(__file__).resolve().parent
    original=a.xml.read_bytes(); patched=patch(original)
    prebuilt=a.ndk/"toolchains/llvm/prebuilt"
    tools=next(prebuilt.glob("linux-*/bin"))
    with tempfile.TemporaryDirectory() as tmp, zipfile.ZipFile(a.out,"w",zipfile.ZIP_DEFLATED) as z:
        for triple,lib in [("aarch64-linux-android","lib64"),("armv7a-linux-androideabi","lib")]:
            so=pathlib.Path(tmp)/lib
            subprocess.run([str(tools/(triple+"28-clang")),"-std=c11","-D_POSIX_C_SOURCE=200809L","-O2","-fPIC","-shared","-fvisibility=hidden","-Wl,-z,max-page-size=16384","-o",str(so),str(here/"effect.c"),"-lm"],check=True)
            z.write(so,"system/vendor/"+lib+"/soundfx/libghostmic_system.so")
        z.writestr("system/vendor/etc/audio_effects.xml",patched)
        z.writestr("module.prop","id=ghostmic_system\nname=Ghost Mic System (experimental)\nversion=0.1\nversionCode=1\nauthor=Ghost Mic\ndescription=Legacy capture preprocessing; device-specific; defaults to bypass.\n")
        z.writestr("customize.sh","#!/system/bin/sh\n[ \"$ARCH\" = arm64 ] || abort 'ARM64 device required'\n[ -f /vendor/etc/audio_effects.xml ] || abort 'Legacy vendor config missing'\n[ \"$(sha256sum /vendor/etc/audio_effects.xml | cut -d ' ' -f1)\" = "+hashlib.sha256(original).hexdigest()+" ] || abort 'Original XML differs; rebuild for this device'\nset_perm_recursive \"$MODPATH/system\" 0 0 0755 0644\n")
        z.writestr("uninstall.sh","#!/system/bin/sh\nsetprop persist.vendor.audio.ghostmic 0,1,0,80\n")
if __name__=="__main__": main()
