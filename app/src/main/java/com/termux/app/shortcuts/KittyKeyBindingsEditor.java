package com.termux.app.shortcuts;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class KittyKeyBindingsEditor {
    private KittyKeyBindingsEditor() {}

    public static void show(Activity activity, KittyKeyBindings bindings) {
        int padding = (int) (16 * activity.getResources().getDisplayMetrics().density);
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(padding, padding, padding, 0);
        TextView status = new TextView(activity);
        status.setText(bindings.file() + "\nApply saves and reloads immediately. Removing a binding passes its keys to the terminal.");
        layout.addView(status);
        EditText editor = new EditText(activity);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setTextSize(13);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE |
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setGravity(android.view.Gravity.TOP);
        try { editor.setText(bindings.read()); }
        catch (Exception error) {
            status.setText("Cannot read configuration: " + error.getMessage());
            editor.setText(KittyKeyBindings.DEFAULT_CONFIG);
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(editor);
        layout.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Kitty key bindings")
            .setView(layout).setPositiveButton("Apply", null).setNegativeButton("Cancel", null)
            .setNeutralButton("Reload file", null).create();
        dialog.setOnShowListener(ignored -> {
            int height = activity.getResources().getDisplayMetrics().heightPixels * 3 / 4;
            dialog.getWindow().setLayout(-1, height);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                try {
                    bindings.save(editor.getText().toString());
                    dialog.dismiss();
                    android.widget.Toast.makeText(activity, "Key bindings applied", android.widget.Toast.LENGTH_SHORT).show();
                } catch (Exception error) { editor.setError(error.getMessage()); }
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> {
                try {
                    bindings.reload();
                    editor.setText(bindings.read());
                    status.setText("Key bindings reloaded from " + bindings.file());
                } catch (Exception error) { editor.setError(error.getMessage()); }
            });
        });
        dialog.show();
    }
}
