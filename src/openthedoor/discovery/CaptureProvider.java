package openthedoor.discovery;

import java.io.IOException;
import java.util.function.BooleanSupplier;

@FunctionalInterface
public interface CaptureProvider {
    void capture(String device,String filter,int snaplen,Wire.Sink target,BooleanSupplier stopped)throws IOException;
}
