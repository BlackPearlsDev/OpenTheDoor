package openthedoor.desktop;

import java.util.Locale;
import java.util.ResourceBundle;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import openthedoor.inspection.InvestigationPlanner;

class GuidedCopyTest {
    @Test void allPlanOutcomesAndLiveMessagesAreRenderable() {
        for(var locale:new Locale[]{Locale.ROOT, Locale.FRENCH}) {
            var words=ResourceBundle.getBundle("openthedoor.desktop.messagesGuide",locale);
            for(var method:InvestigationPlanner.Method.values())assertFalse(words.getString("method."+method).isBlank());
            for(var reason:InvestigationPlanner.Reason.values())assertFalse(words.getString("reason."+reason).isBlank());
            for(var key:new String[]{"packets","messages"}) {
                var label=words.getString(key);
                var metrics=words.getString("metrics").formatted(2L,label,321L,1024L,5L);
                assertTrue(metrics.contains(label) && metrics.contains("321") && metrics.contains("1024"));
            }
            assertTrue(words.getString("coverage").formatted(2,7,3,1).contains("7"));
            assertTrue(words.getString("saved").formatted(20L,1L).contains("20"));
            assertTrue(words.getString("detected").formatted(4,3).contains("4"));
        }
    }
}
