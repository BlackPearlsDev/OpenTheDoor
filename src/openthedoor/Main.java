package openthedoor;

import openthedoor.cli.Commands;
import openthedoor.cli.DiscoveryCommands;
import openthedoor.core.Workbench;
import openthedoor.desktop.WorkspaceApp;
import openthedoor.ui.DesktopUi;

import java.nio.file.Path;
import java.util.Locale;

public final class Main {
    private Main() {}

    public static void main(String[] args) {
        try {
            launch(args);
        } catch (Exception e) {
            String message = e instanceof NumberFormatException ? "Port must be 1–65535" : e.getMessage();
            System.err.println("[ERROR] " + (message == null ? e.getClass().getSimpleName() : message));
            System.exit(1);
        }
    }

    static void launch(String[] args) throws Exception {
        String command = args.length == 0 ? "--desktop" : args[0].toLowerCase(Locale.ROOT);
        switch (command) {
            case "--desktop" -> WorkspaceApp.open();
            case "--ui", "--legacy-ui" -> DesktopUi.launch(args.length >= 2 ? args[1] : "config.properties");
            case "--version" -> System.out.println("OpenTheDoor " + Workbench.VERSION);
            case "--help", "-h" -> System.out.println("""
                    OpenTheDoor
                      --desktop                         JavaFX desktop (default)
                      --ui [config.properties]          Classic configuration editor
                      --cli [config.properties [host [port]]]
                      --doctor [port]                   Local environment and port check
                      --network <workspace> <project-id> [listener-id ...]   Local V2, no payloads
                      --capture interfaces               Local inventory only
                      --capture <workspace> <project-id> demo | history | import <path> [--copy]
                      --capture <workspace> <project-id> correlate <id> | view <id> <table> [offset] --private
                      --capture <workspace> <project-id> resume <id> | export <id> <format> <path> [--raw]
                      --capture <workspace> <project-id> live <device> "<targeted filter>" <seconds> --authorized
                      --inspect plan <file> --private    Static client hints only
                      --inspect <workspace> <project-id> demo | list | codex <new.zip>
                      --inspect <workspace> <project-id> follow <C/id|L/id> <flow> --private
                      --inspect <workspace> <project-id> search <C/id|L/id> <flow> <P|A|B> <type> <pattern> --private
                      --inspect <workspace> <project-id> decode <range> <format> --private
                      --inspect <workspace> <project-id> lab-demo | profiles | lab-import <file> --private
                      --inspect <workspace> <project-id> lab-test <profile> <revision> <reference-or-0> --private
                      --inspect <workspace> <project-id> lab-apply <profile> <revision> <range> --private
                      --inspect <workspace> <project-id> lab-add <profile> <range> <cohort> --private
                      --inspect <workspace> <project-id> lab-export <profile> <revision> <new.json> --private
                      --version
                    Modes: auto, tcp-listen, http-listen (plain HTTP), tcp-proxy, apk-scan
                    """);
            case "--inspect" -> openthedoor.cli.InspectionCommands.run(args);
            case "--network" -> Commands.network(args);
            case "--capture" -> DiscoveryCommands.run(args);
            case "--doctor" -> Commands.doctor(args);
            default -> {
                int offset = command.equals("--cli") ? 1 : 0;
                Path file = Path.of(args.length > offset ? args[offset] : "config.properties");
                var config = Commands.configuration(args, offset, file);
                if (config.getMode().equalsIgnoreCase("ui") || config.getMode().equalsIgnoreCase("desktop")) {
                    DesktopUi.launch(file.toString());
                } else {
                    Commands.run(config, file);
                }
            }
        }
    }
}
