package io.sctelemetry.core.util;

public final class HtmlUtil {

    public static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    public static String esc(Object o) {
        return esc(o == null ? null : o.toString());
    }
}
