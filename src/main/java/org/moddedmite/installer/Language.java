package org.moddedmite.installer;

import java.util.Locale;
import java.util.ResourceBundle;

enum Language {
    ZH("简体中文", Locale.SIMPLIFIED_CHINESE),
    EN("English", Locale.ENGLISH);

    private static volatile Language current = forLocale(Locale.getDefault(Locale.Category.DISPLAY));
    private final String label;
    final Locale locale;
    private final ResourceBundle messages;

    Language(String label, Locale locale) {
        this.label = label;
        this.locale = locale;
        messages = ResourceBundle.getBundle("org.moddedmite.installer.messages", locale,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }

    static Language forLocale(Locale locale) {
        return "zh".equals(locale.getLanguage()) ? ZH : EN;
    }

    static Language current() { return current; }

    void select() { current = this; }

    static String text(String key, Object... args) {
        Language language = current;
        String pattern = language.messages.getString(key);
        return args.length == 0 ? pattern : String.format(language.locale, pattern, args);
    }

    @Override public String toString() { return label; }
}
