package openthedoor.storage;

import com.google.gson.Gson;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import openthedoor.capture.CaptureSchema;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;

import static openthedoor.storage.Database.*;

/** Portable settings use an allowlist. Private backups preserve all tables. */
final class ProjectExchange {
    record Settings(String format,String mode,int port,long quota) {}
    private static final String FORMAT = "OpenTheDoor/1";
    private ProjectExchange() {}

    static void export(Project p,Path target) throws IOException {
        var settings = new Settings(FORMAT,p.mode(),p.port(),p.quotaBytes());
        Path temp = Files.createTempFile(target.getParent(),".otd-", ".tmp");
        try {
            Files.writeString(temp,new Gson().toJson(settings));
            Files.move(temp,target);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static Settings read(Path file) throws IOException {
        Path input = file.toAbsolutePath().normalize();
        WorkspaceFiles.rejectLinks(input);
        if (!Files.isRegularFile(input, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing profile");
        byte[] bytes;
        try (var stream = Files.newInputStream(input,LinkOption.NOFOLLOW_LINKS)) {
            bytes = stream.readNBytes(4097);
        }
        if (bytes.length > 4096) throw new IOException("Profile too large");
        try (var in = new JsonReader(new StringReader(new String(bytes,StandardCharsets.UTF_8)))) {
            in.setStrictness(Strictness.STRICT);
            String mode = null;
            int port = -1;
            long quota = -1;
            var seen = new HashSet<String>();
            in.beginObject();
            while (in.hasNext()) {
                var key = in.nextName();
                if (!seen.add(key)) throw new IOException("Repeated profile field");
                switch (key) {
                    case "format" -> {
                        if (!FORMAT.equals(in.nextString())) throw new IOException("Unknown profile format");
                    }
                    case "mode" -> mode = in.nextString();
                    case "port" -> port = Integer.parseInt(numberToken(in));
                    case "quota" -> quota = Long.parseLong(numberToken(in));
                    default -> throw new IOException("Unknown profile field");
                }
            }
            in.endObject();
            if (in.peek() != JsonToken.END_DOCUMENT || seen.size() != 4) throw new IOException("Invalid profile");
            Project.validateSettings(mode,port,quota);
            return new Settings(FORMAT,mode,port,quota);
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new IOException("Cannot import profile",e);
        }
    }

    private static String numberToken(JsonReader in) throws IOException {
        if (in.peek() != JsonToken.NUMBER) throw new IOException("Expected a numeric field");
        return in.nextString();
    }

    static void backup(Connection db,Path output) throws IOException, SQLException {
        Path temp = Files.createTempFile(output.getParent(),".otd-", ".sqlite");
        try {
            try (var command = db.prepareStatement("VACUUM INTO ?")) {
                command.setString(1,temp.toString());
                command.execute();
            }
            try (var copy = Database.connect(temp,false)) {
                if (!integrity(copy)) throw new SQLException("Backup integrity failed");
            }
            Files.move(temp,output);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Restore works on a private copy only. Neither the source file nor an existing project is modified. */
    static void restore(Path source,Path target,String id,String name) throws SQLException, IOException {
        Path input = source.toAbsolutePath().normalize();
        WorkspaceFiles.rejectLinks(input);
        if (!Files.isRegularFile(input, LinkOption.NOFOLLOW_LINKS)
                || Files.exists(input.resolveSibling(input.getFileName()+"-wal"))
                || Files.exists(input.resolveSibling(input.getFileName()+"-journal"))
                || Files.size(input) > Files.getFileStore(target.getParent()).getUsableSpace()) {
            throw new IOException("Choose a standalone database backup");
        }
        Files.copy(input,target,LinkOption.NOFOLLOW_LINKS);
        WorkspaceFiles.existing(target);
        try (var db = Database.connect(target,false)) {
            Database.initialise(db,false);
            try (var reference = DriverManager.getConnection("jdbc:sqlite::memory:")) {
                Database.migrate(reference,0,Database.VERSION);
                if (!schema(reference).equals(schema(db))) throw new SQLException("Unrecognized backup schema");
            }
            if (!integrity(db)) throw new SQLException("Invalid backup");
            transaction(db, c -> {
                execute(c,"UPDATE lab_bindings SET target=? WHERE scope='PROJECT' AND target=(SELECT id FROM projects)",id);
                execute(c,"UPDATE projects SET id=?,name=?,archived=0,modified=?",id,name,System.currentTimeMillis());
                execute(c,"UPDATE sessions SET project_id=?",id);
                CaptureSchema.recover(c);
                DiscoverySchema.recover(c);
                return null;
            });
        }
    }

    private static List<String> schema(Connection db) throws SQLException {
        return rows(db, """
                SELECT sql FROM sqlite_schema WHERE name NOT GLOB 'sqlite_*' AND sql IS NOT NULL
                ORDER BY type,name""", r -> r.getString(1));
    }
}
