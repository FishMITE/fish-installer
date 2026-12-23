package org.moddedmite.installer;

import java.util.Locale;
import java.util.ResourceBundle;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LanguageTest {
    @Test void usesDisplayLanguageWithEnglishFallback() {
        assertEquals(Language.ZH, Language.forLocale(Locale.CHINA));
        assertEquals(Language.ZH, Language.forLocale(Locale.TAIWAN));
        assertEquals(Language.EN, Language.forLocale(Locale.US));
        assertEquals(Language.EN, Language.forLocale(Locale.JAPAN));
    }

    @Test void translationsHaveMatchingKeysAndPlaceholders() {
        String base = "org.moddedmite.installer.messages";
        var en = ResourceBundle.getBundle(base, Locale.ENGLISH);
        var zh = ResourceBundle.getBundle(base, Locale.CHINESE);
        assertEquals(Locale.ENGLISH, en.getLocale());
        assertEquals(Locale.CHINESE, zh.getLocale());
        assertEquals(en.keySet(), zh.keySet());
        for (String key : en.keySet()) {
            String english = en.getString(key);
            String chinese = zh.getString(key);
            assertFalse(english.isBlank() || chinese.isBlank(), key);
            assertEquals(english.split("%s", -1).length, chinese.split("%s", -1).length, key);
        }
    }

    @Test void switchingUpdatesProgressAndValidationMessages() {
        Language original = Language.current();
        try {
            Language.EN.select();
            assertEquals("Preparing the MITE R195 patch", Language.text("mite.patch", MiteRelease.R195));
            assertEquals("Unsupported operating system Other",
                    assertThrows(IllegalArgumentException.class, () -> FishRuntime.platform("Other", "arm64")).getMessage());
            Language.ZH.select();
            assertEquals("准备 MITE R195 补丁", Language.text("mite.patch", MiteRelease.R195));
            assertEquals("不支持的系统 Other",
                    assertThrows(IllegalArgumentException.class, () -> FishRuntime.platform("Other", "arm64")).getMessage());
        } finally {
            original.select();
        }
    }
}
