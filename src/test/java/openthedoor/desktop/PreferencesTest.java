package openthedoor.desktop;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.ResourceBundle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class PreferencesTest {
    @TempDir Path temp;

    @Test void defaultThemeAndLanguagePersistSeparatelyFromLegacyConfiguration() throws Exception {
        Path settings = temp.resolve("state/desktop.properties");
        var p = new Preferences(settings);
        assertFalse(p.french());
        assertFalse(p.light());
        assertFalse(Files.exists(settings));
        assertTrue(p.change(true, true));
        var saved = new Preferences(settings);
        assertTrue(saved.french());
        assertTrue(saved.light());
    }

    @Test void invalidPreferenceFileIsPreserved() throws Exception {
        Path settings = Files.writeString(temp.resolve("prefs"), "language=\\uZZZZ");
        var p = new Preferences(settings);
        assertFalse(p.readable());
        assertFalse(p.change(true, true));
        assertEquals("language=\\uZZZZ", Files.readString(settings));
    }

    @Test void translationsAreComplete() throws Exception {
        var english = ResourceBundle.getBundle("openthedoor.desktop.messages", Locale.ROOT);
        try (var in = getClass().getResourceAsStream("messages_fr.properties")) {
            var french = new java.util.PropertyResourceBundle(in);
            assertEquals(english.keySet(), french.keySet());
            for (String key : english.keySet()) assertFalse(french.getString(key).isBlank());
        }
    }
}
