package openthedoor.desktop;

import com.sun.javafx.scene.input.DragboardHelper;
import com.sun.javafx.tk.TKClipboard;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.input.*;
import openthedoor.discovery.Wire.Link;
import openthedoor.discovery.Wire.Packet;
import openthedoor.discovery.decode.ExampleFrames;
import openthedoor.discovery.pcap.PcapWriter;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** Generated test inputs only. Never execute the PE or open a system clipboard. */
final class JourneyInputs {
    static final String SECRET = "QaSyntheticToken91";

    static Path windows(Path folder, String server) throws Exception {
        // PE32 data section with no code and no entry point.
        var image = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN);
        image.putShort((short) 0x5a4d).putInt(60, 128).putInt(128, 0x4550);
        image.putShort(132, (short) 0x14c).putShort(134, (short) 1);
        image.putShort(148, (short) 224).putShort(150, (short) 2).putShort(152, (short) 0x10b);
        image.putInt(244, 16).position(376).put(".data".getBytes(US_ASCII));
        image.putInt(384, 512).putInt(388, 0x2000).putInt(392, 512).putInt(396, 512);
        image.position(512).put(("server=" + server).getBytes(US_ASCII));
        return Files.write(folder.resolve("Lab.exe"), image.array(), CREATE_NEW);
    }

    static Path android(Path folder) throws Exception {
        Path apk = folder.resolve("Lab.apk");
        try (var zip = new ZipOutputStream(Files.newOutputStream(apk, CREATE_NEW))) {
            zip.putNextEntry(new ZipEntry("AndroidManifest.xml"));
            zip.write("<manifest package=\"example.lab\"><application/></manifest>".getBytes(US_ASCII));
            zip.putNextEntry(new ZipEntry("assets/config.properties"));
            zip.write(("server=https://api.example.test:443/login?token=" + SECRET).getBytes(US_ASCII));
        }
        return apk;
    }

    static Path reference(Path folder) throws Exception {
        Path file = folder.resolve("reference.pcap");
        try (var writer = new PcapWriter(Files.newOutputStream(file, CREATE_NEW), false)) {
            var link = new Link(0, 0, 1, 65535, 6, 0, "", "");
            writer.link(link);
            int i = 0;
            for (byte[] bytes : ExampleFrames.ethernet())
                writer.packet(new Packet(link, 1700000000000000L + i++, bytes.length, -1, bytes));
        }
        return file;
    }

    /** Test-only peer. JavaFX dispatches to the application's real drag handlers. */
    static boolean drop(Node area, Path... paths) {
        var files = Arrays.stream(paths).map(Path::toFile).toList();
        DataFormat format = files.isEmpty() ? DataFormat.PLAIN_TEXT : DataFormat.FILES;
        Object value = files.isEmpty() ? "synthetic text" : files;
        var clipboard = (TKClipboard) Proxy.newProxyInstance(TKClipboard.class.getClassLoader(),
                new Class<?>[]{TKClipboard.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getContentTypes" -> Set.of(format);
                    case "hasContent" -> format.equals(args[0]);
                    case "getContent" -> format.equals(args[0]) ? value : null;
                    case "getTransferModes" -> Set.of(TransferMode.COPY);
                    case "setSecurityContext" -> null;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        var board = DragboardHelper.createDragboard(clipboard);
        var source = new Label("Synthetic files");
        var point = area.localToScene(area.getBoundsInLocal());
        var screen = area.localToScreen(area.getBoundsInLocal());
        var pick = new PickResult(area, point.getCenterX(), point.getCenterY());
        for (var type : List.of(DragEvent.DRAG_OVER, DragEvent.DRAG_DROPPED)) {
            var event = new DragEvent(area, area, type, board, point.getCenterX(), point.getCenterY(),
                    screen.getCenterX(), screen.getCenterY(), TransferMode.COPY, source, area, pick);
            Event.fireEvent(area, event);
            if (type == DragEvent.DRAG_OVER && !event.isAccepted()) return false;
            if (type == DragEvent.DRAG_DROPPED) return event.isDropCompleted();
        }
        throw new AssertionError("Drag event missing");
    }
}
