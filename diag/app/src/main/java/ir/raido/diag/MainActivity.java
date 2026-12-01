package ir.raido.diag;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

public class MainActivity extends Activity {
    private static final int SHARE_LIMIT = 90000;
    private TextView out;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * getResources().getDisplayMetrics().density);
        root.setPadding(p, p * 3, p, p * 3);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        TextView help = new TextView(this);
        help.setText("۱) سرویس «تست رایدو» را روشن کن.\n۲) اسنپ راننده را باز کن و صبر کن درخواست بیاید.\n"
                + "۳) برگرد اینجا و «اشتراک‌گذاری گزارش» را بزن.\n"
                + "گزارش شامل متن صفحهٔ اسنپ است؛ پیش از ارسال نام و شمارهٔ مسافر را پاک کن.");
        root.addView(help);
        button(root, "تنظیمات دسترسی‌پذیری", () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        CheckBox deep = new CheckBox(this);
        deep.setText("حالت عمیق (فقط اگر گفته شد)");
        deep.setChecked(DumpService.deep(this));
        deep.setOnCheckedChangeListener((v, on) -> {
            getSharedPreferences("p", 0).edit().putBoolean("deep", on).apply();
            if (DumpService.live != null) DumpService.live.applyDeep(on);
        });
        root.addView(deep);

        button(root, "اشتراک‌گذاری گزارش", () -> {
            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report());
            startActivity(Intent.createChooser(i, "گزارش"));
        });
        button(root, "کپی گزارش", () -> {
            ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("diag", report()));
            Toast.makeText(this, "کپی شد", Toast.LENGTH_SHORT).show();
        });
        button(root, "پاک کردن گزارش‌ها", () -> {
            File[] files = reports();
            for (File f : files) f.delete();
            show();
        });

        out = new TextView(this);
        out.setTextSize(11);
        out.setTextIsSelectable(true);
        root.addView(out);
        ScrollView s = new ScrollView(this);
        s.addView(root);
        setContentView(s);
    }

    @Override protected void onResume() { super.onResume(); show(); }

    private void button(LinearLayout root, String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(v -> action.run());
        root.addView(b);
    }

    private File[] reports() {
        File[] f = getFilesDir().listFiles((d, n) -> n.endsWith(".txt"));
        return f == null ? new File[0] : f;
    }

    /** صفحه‌های درخواست اول، تازه‌ترین بالا. */
    private String report() {
        File[] files = reports();
        Arrays.sort(files, (a, b) -> {
            boolean x = a.getName().startsWith("offer"), y = b.getName().startsWith("offer");
            if (x != y) return x ? -1 : 1;
            return b.getName().compareTo(a.getName());
        });
        StringBuilder s = new StringBuilder("android=" + android.os.Build.VERSION.SDK_INT + " " + android.os.Build.MODEL);
        try { s.append(" snapp=").append(getPackageManager().getPackageInfo("cab.snapp.driver", 0).versionName); }
        catch (Throwable ignored) {}
        s.append(" files=").append(files.length).append('\n');
        for (File f : files) {
            try { s.append("\n===== ").append(f.getName()).append('\n')
                    .append(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)); }
            catch (Throwable ignored) {}
            if (s.length() > SHARE_LIMIT) break;
        }
        return s.length() > SHARE_LIMIT ? s.substring(0, SHARE_LIMIT) : s.toString();
    }

    private void show() {
        String r = report();
        out.setText(r.length() > 4000 ? r.substring(0, 4000) + "…" : r);
    }
}
