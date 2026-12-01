package ir.tripanalyzer.app;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * کارت درخواست اسنپ راننده 5.21: خطوط «دقیقه/کیلومتر» دیگر در درخت Accessibility نیستند.
 * متن موجود: [مبلغ‌های روی نقشه] ، کرایه + «تومان» ، آدرس‌ها ، «X تومان در هر دقیقه» ، «قبول سفر».
 * کرایه = آخرین مبلغ پیش از «در هر دقیقه»؛ زمان کل = کرایه ÷ نرخ دقیقه‌ای.
 * کیلومتر داده نمی‌شود و TripEngine آن را از زمان تخمین می‌زند.
 */
public final class SnappCardParser {
    private static final String NUM = "(\\d{1,3}(?:,\\d{3})+|\\d+)";
    private static final Pattern PER_MINUTE = Pattern.compile(NUM + "\\s*تومان\\s*در\\s*هر\\s*دقیقه");
    private static final Pattern AMOUNT = Pattern.compile(NUM + "\\s*تومان");
    private static final Pattern OLD_LAYOUT_TIME = Pattern.compile("\\d+\\s*دقیقه");
    private static final int MAX_TOTAL_MIN = 180;

    private SnappCardParser() {}

    /** اگر متن، کارت جدید نباشد همان ورودی بدون تغییر برمی‌گردد. */
    public static NotificationParser.Parsed apply(String raw, NotificationParser.Parsed parsed) {
        if (raw == null || !raw.contains("قبول")) return parsed;
        String text = normalize(raw);
        Matcher rate = PER_MINUTE.matcher(text);
        if (!rate.find()) return parsed;
        // قالب قدیمی (دارای «۹ دقیقه») دست‌نخورده می‌ماند
        if (OLD_LAYOUT_TIME.matcher(text).find()) return parsed;

        double perMinute = number(rate.group(1));
        Matcher amount = AMOUNT.matcher(text.substring(0, rate.start()));
        double fare = 0;
        while (amount.find()) fare = number(amount.group(1));
        if (fare <= 0 || perMinute <= 0) return parsed;
        long minutes = Math.round(fare / perMinute);
        // مبلغ نامربوط (مثلاً درآمد روز وقتی کارت هنوز کامل بار نشده) → تحلیل نکن
        if (minutes < 1 || minutes > MAX_TOTAL_MIN) return parsed;
        return new NotificationParser.Parsed(fare, null, null, null, (double) minutes, false);
    }

    private static double number(String s) {
        return Double.parseDouble(s.replace(",", ""));
    }

    private static String normalize(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '۰' && c <= '۹') c = (char) ('0' + (c - '۰'));
            else if (c >= '٠' && c <= '٩') c = (char) ('0' + (c - '٠'));
            else if (c == '٬' || c == '،' && i > 0 && i + 1 < s.length()
                    && Character.isDigit(s.charAt(i - 1)) && Character.isDigit(s.charAt(i + 1))) c = ',';
            else if (c == '‌' || c == '‏' || c == '‎') c = ' ';
            b.append(c);
        }
        return b.toString();
    }
}
