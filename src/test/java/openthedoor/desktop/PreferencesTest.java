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

    @Test void layoutAndControlsSurviveLanguageAndThemeChanges() throws Exception {
        Path file=Files.writeString(temp.resolve("prefs"),"other.setting=unrelated\nlayout.panel=NaN\n");
        var p=new Preferences(file);
        assertEquals(.5,p.dimension("panel",.5,.1,.9));
        p.layout("panel",.42);
        p.layout("packetTable.format.visible",false);
        assertTrue(p.save());
        assertTrue(p.change(true,true));
        var read=new Preferences(file);
        assertEquals(.42,read.dimension("panel",.5,.1,.9));
        assertEquals(.5,read.dimension("panel",.5,.6,.9));
        assertFalse(read.flag("packetTable.format.visible",true));
        assertTrue(Files.readString(file).contains("other.setting=unrelated"));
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
