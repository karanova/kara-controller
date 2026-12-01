package com.vurgun.karacontroller;

import java.util.Locale;

/**
 * Tiny two-language helper. Turkish when the device language is Turkish, English otherwise.
 * Strings live next to the code that uses them: {@code L.t("Türkçe", "English")}.
 */
final class L {
    private L() { }

    static final boolean TR = "tr".equals(Locale.getDefault().getLanguage());

    static String t(String tr, String en) { return TR ? tr : en; }
}
