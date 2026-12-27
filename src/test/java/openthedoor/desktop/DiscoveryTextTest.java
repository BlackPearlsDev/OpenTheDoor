package openthedoor.desktop;

import java.io.IOException;
import java.util.PropertyResourceBundle;
import openthedoor.discovery.Discovery.View;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DiscoveryTextTest {
    private PropertyResourceBundle read(String name) throws IOException {
        try (var input = getClass().getResourceAsStream(name + ".properties")) {
            assertNotNull(input, name);
            return new PropertyResourceBundle(input);
        }
    }

    @Test void allDesktopBundlesHaveMatchingKeysAndValuesInBothLanguages() throws IOException {
        for (String name : new String[] {"messages", "messagesNetwork", "messagesDiscovery", "messagesTools", "messagesInspector",
                "messagesGuide", "messagesSimple", "messagesAndroid", "messagesEasy", "messagesObserve", "messagesActions"}) {
            var en = read(name);
            var fr = read(name + "_fr");
            assertEquals(en.keySet(), fr.keySet(), name);
            for (String key : en.keySet()) {
                assertFalse(en.getString(key).isBlank(), key);
                assertFalse(fr.getString(key).isBlank(), key);
            }
        }
    }

    @Test void everyProjectionAndColumnHasABilingualLabel() throws IOException {
        var labels = read("messagesDiscovery");
        for (var view : View.values()) {
            assertTrue(labels.containsKey("view." + view), view.name());
            for (String key : view.columns) assertTrue(labels.containsKey("col." + key), key);
        }
    }
}
