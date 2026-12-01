package ir.raido.diag;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** فقط متن صفحه‌های اسنپ راننده را در حافظهٔ داخلی همین ابزار ثبت می‌کند. */
public class DumpService extends AccessibilityService {
    private static final String SNAPP = "cab.snapp.driver";
    // سقف‌های فعلی RAIDO
    private static final int R_DEPTH = 22, R_NODES = 800, R_CHARS = 16000;
    // سقف‌های این ابزار
    private static final int MAX_DEPTH = 80, MAX_NODES = 6000, MAX_CHARS = 60000;
    private static final int KEEP_OFFER = 5, KEEP_OTHER = 5;

    static volatile DumpService live;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean pending;
    private long firstEvent;
    private String lastSignature = "";
    private int lastEventType;
    private final Runnable task = this::capture;

    @Override protected void onServiceConnected() {
        live = this;
        applyDeep(deep(this));
    }

    @Override public void onDestroy() { live = null; handler.removeCallbacksAndMessages(null); super.onDestroy(); }
    @Override public void onInterrupt() {}

    static boolean deep(Context c) { return c.getSharedPreferences("p", 0).getBoolean("deep", false); }

    /** حالت عمیق: اجزایی که «برای دسترس‌پذیری مهم نیستند» هم خوانده می‌شوند. */
    void applyDeep(boolean on) {
        AccessibilityServiceInfo i = getServiceInfo();
        if (i == null) return;
        if (on) i.flags |= AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
        else i.flags &= ~AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
        setServiceInfo(i);
        lastSignature = "";
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null || e.getPackageName() == null || !SNAPP.contentEquals(e.getPackageName())) return;
        int t = e.getEventType();
        if (t != 32 && t != 2048 && t != 4194304) return;
        lastEventType = t;
        long now = SystemClock.uptimeMillis();
        if (!pending) { pending = true; firstEvent = now; }
        handler.removeCallbacks(task);
        handler.postDelayed(task, Math.max(0, Math.min(300, firstEvent + 700 - now)));
    }

    private static final class Walk {
        final StringBuilder lines = new StringBuilder();
        final StringBuilder all = new StringBuilder();
        int nodes, maxDepth, texts, nullChildren;
        // شبیه‌سازی همان پیمایش RAIDO
        int rNodes, rChars;
        final StringBuilder rText = new StringBuilder();
    }

    private void walk(Walk w, AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > MAX_DEPTH || w.nodes > MAX_NODES || w.all.length() > MAX_CHARS) return;
        boolean rSees = depth <= R_DEPTH && w.rNodes <= R_NODES && w.rChars <= R_CHARS;
        w.nodes++;
        w.maxDepth = Math.max(w.maxDepth, depth);
        CharSequence pkg = n.getPackageName();
        if (pkg == null || SNAPP.contentEquals(pkg)) {
            if (!n.isPassword()) {
                CharSequence[] values = {n.getText(), n.getContentDescription(),
                        android.os.Build.VERSION.SDK_INT >= 28 ? n.getTooltipText() : null};
                String[] kinds = {"T", "D", "TIP"};
                for (int k = 0; k < values.length; k++) {
                    if (values[k] == null || values[k].toString().trim().isEmpty()) continue;
                    String s = values[k].toString();
                    w.texts++;
                    w.all.append(s).append('\n');
                    String cls = String.valueOf(n.getClassName());
                    cls = cls.substring(cls.lastIndexOf('.') + 1);
                    w.lines.append(rSees ? "  " : "X ").append(kinds[k]).append(" d").append(depth)
                            .append(" #").append(w.nodes).append(' ').append(cls)
                            .append(n.isVisibleToUser() ? "" : " (hidden)")
                            .append(": ").append(s.replace("\n", "\\n")).append('\n');
                    if (rSees) { w.rText.append(s).append('\n'); w.rChars += s.length() + 1; }
                }
                if (rSees) w.rNodes++;
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = null;
            try { c = n.getChild(i); } catch (Throwable ignored) {}
            if (c == null) w.nullChildren++;
            else walk(w, c, depth + 1);
        }
    }

    private void capture() {
        pending = false;
        try {
            Walk w = new Walk();
            StringBuilder windows = new StringBuilder();
            List<AccessibilityWindowInfo> list = getWindows();
            if (list != null) for (AccessibilityWindowInfo wi : list) {
                AccessibilityNodeInfo root = wi.getRoot();
                windows.append("window type=").append(wi.getType()).append(" layer=").append(wi.getLayer())
                        .append(" pkg=").append(root == null ? "(no root)" : String.valueOf(root.getPackageName())).append('\n');
                if (root != null) walk(w, root, 0);
            }
            if (w.nodes == 0) {
                windows.append("fallback: active window\n");
                walk(w, getRootInActiveWindow(), 0);
            }
            String signature = w.all.toString() + "|" + (w.texts == 0 ? w.nodes : 0);
            if (signature.equals(lastSignature)) return;
            lastSignature = signature;

            String all = w.all.toString();
            boolean offer = all.contains("قبول") || all.contains("تا مبد");
            String report = "time=" + new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date())
                    + " event=" + lastEventType + " deep=" + deep(this) + "\n"
                    + "nodes=" + w.nodes + " maxDepth=" + w.maxDepth + " texts=" + w.texts
                    + " nullChildren=" + w.nullChildren + "\n"
                    + "raidoTextChars=" + w.rText.length() + " fullTextChars=" + all.length() + "\n"
                    + windows + "(X = خارج از سقف RAIDO)\n" + w.lines;
            save(offer ? "offer" : "other", report, offer ? KEEP_OFFER : KEEP_OTHER);
        } catch (Throwable t) {
            save("error", String.valueOf(t), 1);
        }
    }

    private void save(String kind, String report, int keep) {
        try {
            File f = new File(getFilesDir(), kind + "-" + System.currentTimeMillis() + ".txt");
            Files.write(f.toPath(), report.getBytes(StandardCharsets.UTF_8));
            File[] same = getFilesDir().listFiles((d, name) -> name.startsWith(kind + "-"));
            if (same == null || same.length <= keep) return;
            java.util.Arrays.sort(same);
            for (int i = 0; i < same.length - keep; i++) same[i].delete();
        } catch (Throwable ignored) {}
    }
}
