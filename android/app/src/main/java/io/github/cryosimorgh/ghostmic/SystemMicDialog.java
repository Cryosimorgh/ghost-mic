package io.github.cryosimorgh.ghostmic;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.*;
import java.util.concurrent.TimeUnit;

final class SystemMicDialog {
    static void show(Activity activity) {
        LinearLayout panel=new LinearLayout(activity); panel.setOrientation(LinearLayout.VERTICAL); panel.setPadding(24,16,24,16);
        TextView note=new TextView(activity); note.setText("Experimental root module required. Stop local capture before using system mode. Applying a setting does not prove the active app is processed."); panel.addView(note);
        Switch enabled=new Switch(activity); enabled.setText("System processing"); panel.addView(enabled);
        Switch filter=new Switch(activity); filter.setText("High-pass"); filter.setChecked(true); panel.addView(filter);
        NumberPicker gain=new NumberPicker(activity); gain.setMinValue(0); gain.setMaxValue(120); gain.setFormatter(i->(i-24)+" dB"); gain.setValue(30);
        TextView g=new TextView(activity); g.setText("Gain (dB)"); panel.addView(g); panel.addView(gain);
        EditText hz=new EditText(activity); hz.setInputType(android.text.InputType.TYPE_CLASS_NUMBER); hz.setText("80"); hz.setHint("Cutoff (20–1000 Hz)"); panel.addView(hz);
        TextView status=new TextView(activity); panel.addView(status);
        Button apply=new Button(activity); apply.setText("Apply system settings"); panel.addView(apply);
        apply.setOnClickListener(v -> {
            if(MicService.state.running) { status.setText("Stop local microphone capture first."); return; }
            int cutoff; try { cutoff=Integer.parseInt(hz.getText().toString()); } catch(NumberFormatException e) { status.setText("Invalid cutoff."); return; }
            if(cutoff<20||cutoff>1000) { status.setText("Cutoff must be 20–1000 Hz."); return; }
            gain.clearFocus(); String value=(enabled.isChecked()?1:0)+","+(filter.isChecked()?1:0)+","+(gain.getValue()-24)+","+cutoff;
            apply.setEnabled(false); status.setText("Checking root and module…");
            new Thread(() -> {
                String message;
                try {
                    String cmd="test -f /data/adb/modules/ghostmic_system/module.prop && test ! -e /data/adb/modules/ghostmic_system/disable && setprop persist.vendor.audio.ghostmic "+value+" && test \"$(getprop persist.vendor.audio.ghostmic)\" = "+value;
                    Process p=new ProcessBuilder("su","-c",cmd).redirectErrorStream(true).start();
                    if(!p.waitFor(20,TimeUnit.SECONDS)) { p.destroyForcibly(); message="Root request timed out."; }
                    else message=p.exitValue()==0?"Property applied. Verify effect attachment in active capture session.":"Root denied, module missing/disabled, or property rejected.";
                } catch(Exception e) { message="System control failed: "+e.getMessage(); }
                String result=message; activity.runOnUiThread(() -> { status.setText(result); apply.setEnabled(true); });
            },"GhostMic-system-control").start();
        });
        ScrollView scroll=new ScrollView(activity); scroll.addView(panel);
        new AlertDialog.Builder(activity).setTitle("System microphone (root)").setView(scroll).setPositiveButton("Close",null).show();
    }
}
