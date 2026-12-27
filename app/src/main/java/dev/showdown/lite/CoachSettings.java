package dev.showdown.lite;

import android.content.SharedPreferences;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import java.text.DateFormat;
import java.util.Date;

final class CoachSettings {
    static void show(MainActivity act, SharedPreferences prefs) {
        act.sectionHeader("Private coaching");
        act.addOpt(act.optionRow("Coach address", enabled(prefs) ? "On ›" : "Off ›", null,
                v -> edit(act, prefs)));
        TextView status = Views.text(act, summary(prefs), 14, Emerald.DIM, false);
        status.setPadding(Views.dp(16), Views.dp(10), Views.dp(16), Views.dp(10));
        status.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            final SharedPreferences.OnSharedPreferenceChangeListener listener = (p, key) -> {
                if (key != null && key.startsWith("coach")) status.setText(summary(p));
            };
            public void onViewAttachedToWindow(View v) {
                prefs.registerOnSharedPreferenceChangeListener(listener);
                status.setText(summary(prefs));
            }
            public void onViewDetachedFromWindow(View v) {
                prefs.unregisterOnSharedPreferenceChangeListener(listener);
            }
        });
        act.addOpt(status);
        act.addOpt(act.optionRow("Send now", "›", null, v -> {
            if (!enabled(prefs)) { edit(act, prefs); return; }
            CoachStore.retry();
            act.toast("Checking for unsent battles");
        }));
    }

    private static boolean enabled(SharedPreferences p) {
        return !p.getString("coachUrl", "").isEmpty();
    }

    private static String summary(SharedPreferences p) {
        long when = p.getLong("coachLast", 0);
        String error = p.getString("coachError", "");
        return p.getInt("coachPending", 0) + " waiting · Last sent "
                + (when == 0 ? "never" : DateFormat.getDateTimeInstance(DateFormat.SHORT,
                        DateFormat.SHORT).format(new Date(when)))
                + (error.isEmpty() ? "" : "\n" + error);
    }

    private static void edit(MainActivity act, SharedPreferences prefs) {
        EditText field = new EditText(act);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        field.setSingleLine(true);
        field.setTextColor(Emerald.TTL);
        field.setHintTextColor(Emerald.HINT);
        field.setHint("https://");
        field.setText(prefs.getString("coachUrl", ""));
        new Sheet(act).setTitle("Coach address")
                .setMessage("Saving an HTTPS address sends waiting battles and future updates there, including player names, exact teams, choices, predictions and private notes. Only use a receiver you trust. Clear the address to stop sending.")
                .setView(field).setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (dialog, which) -> {
                    String url = field.getText().toString().trim();
                    if (!url.isEmpty() && !CoachUpload.valid(url)) {
                        act.toast("Address unchanged. Enter a valid HTTPS address.");
                        return;
                    }
                    if (!url.equals(prefs.getString("coachUrl", ""))) {
                        prefs.edit().putString("coachUrl", url).remove("coachLast").remove("coachError").apply();
                    }
                    CoachStore.retry();
                    act.renderFormatList();
                }).show();
    }
}
