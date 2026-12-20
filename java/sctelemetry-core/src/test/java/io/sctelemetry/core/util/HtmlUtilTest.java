package io.sctelemetry.core.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HtmlUtilTest {

    @Test
    void escapesAmpersand() {
        assertEquals("a&amp;b", HtmlUtil.esc("a&b"));
    }

    @Test
    void escapesLessThan() {
        assertEquals("&lt;script&gt;", HtmlUtil.esc("<script>"));
    }

    @Test
    void escapesDoubleQuote() {
        assertEquals("&quot;", HtmlUtil.esc("\""));
    }

    @Test
    void escapesSingleQuote() {
        assertEquals("&#39;", HtmlUtil.esc("'"));
    }

    @Test
    void allSpecialChars() {
        assertEquals("&amp;&lt;&gt;&quot;&#39;", HtmlUtil.esc("&<>\"'"));
    }

    @Test
    void nullReturnsEmpty() {
        assertEquals("", HtmlUtil.esc((String) null));
    }

    @Test
    void plainTextUnchanged() {
        assertEquals("hello world", HtmlUtil.esc("hello world"));
    }

    @Test
    void objectToString() {
        assertEquals("42", HtmlUtil.esc((Object) 42));
    }

    @Test
    void nullObjectReturnsEmpty() {
        assertEquals("", HtmlUtil.esc((Object) null));
    }
}
