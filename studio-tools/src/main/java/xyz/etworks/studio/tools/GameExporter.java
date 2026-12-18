package xyz.etworks.studio.tools;

import xyz.etworks.studio.crate.CrateProjectManager;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Offline export layouts for standalone, VRChat Creator Companion packages, and SteamPipe staging. */
public final class GameExporter {
    public enum Target { STANDALONE, VPM, STEAM }
    public record ExportReport(Path output, List<String> files, List<String> diagnostics) {
        public ExportReport { files = List.copyOf(files); diagnostics = List.copyOf(diagnostics); }
    }

    public ExportReport export(Target target, Path project, Path output, String namespace, String steamAppId,
                               Map<String, Path> platformBuilds) throws IOException {
        Objects.requireNonNull(target);
        if (!Files.isDirectory(project)) throw new IOException("Project directory does not exist: " + project);
        return switch (target) {
            case STANDALONE -> standalone(project, output);
            case VPM -> vpm(project, output, namespace);
            case STEAM -> steam(project, output, steamAppId, platformBuilds == null ? Map.of() : platformBuilds);
        };
    }

    private ExportReport standalone(Path project, Path output) throws IOException {
        Path stage = Files.createTempDirectory("edx-standalone-");
        try {
            Path crate = stage.resolve("project.rbicrate");
            new CrateProjectManager().packCrate(project, crate);
            Path launchSh = stage.resolve("run.sh");
            Files.writeString(launchSh,
                "#!/bin/sh\nset -eu\nMODE=\"${1:-client}\"\ncase \"$MODE\" in\n  client) shift || true; exec java -cp \"$PWD/lib/*\" xyz.etworks.studio.app.StudioApp --project=project --game=marshintine --world=save/marshintine.rbicrate \"$@\";;\n  --headless|--server) shift; exec java -cp \"$PWD/lib/*\" xyz.etworks.studio.app.StudioApp --project=project --headless --server \"$@\";;\n  *) echo 'Usage: run.sh [client|--server]' >&2; exit 2;;\nesac\n",
                StandardCharsets.UTF_8);
            Path launchBat = stage.resolve("run.bat");
            Files.writeString(launchBat,
                "@echo off\r\nif \"%1\"==\"--server\" (\r\n  java -cp \"%~dp0lib\\*\" xyz.etworks.studio.app.StudioApp --project=project --headless --server\r\n) else (\r\n  java -cp \"%~dp0lib\\*\" xyz.etworks.studio.app.StudioApp --project=project --game=marshintine --world=save/marshintine.rbicrate %*\r\n)\r\n",
                StandardCharsets.UTF_8);
            copyTree(project, stage.resolve("project"));
            List<String> diagnostics = new ArrayList<>();
            diagnostics.add("Standalone bundle requires Java 21; it does not contain a redistributable JRE.");
            Path lib = findRuntimeLibDir();
            if (lib != null && Files.isDirectory(lib)) {
                copyTree(lib, stage.resolve("lib"));
            } else {
                Files.createDirectories(stage.resolve("lib"));
                Files.writeString(stage.resolve("lib/README.txt"),
                    "Run ./gradlew installDist and copy app/build/install/edx-studio/lib/* here before distribution.\n",
                    StandardCharsets.UTF_8);
                diagnostics.add("installDist runtime lib directory not found; staged placeholder lib/README.txt.");
            }
            Files.createDirectories(stage.resolve("save"));
            Files.writeString(stage.resolve("README.txt"),
                "EDX-Studio standalone package. Run ./run.sh client (or run.bat) to boot Marshintine directly into TITLE_SCREEN; Save and quit writes verified region chunks to save/marshintine.rbicrate. ./run.sh --server stays headless. Keep project.rbicrate with manifest.sha256 for archive verification. A Java 21 runtime is required.\n",
                StandardCharsets.UTF_8);
            zipDirectory(stage, output);
            return report(output, stage, diagnostics);
        } finally {
            deleteQuietly(stage);
        }
    }

    private static Path findRuntimeLibDir() {
        for (Path candidate : List.of(
            Path.of("app/build/install/edx-studio/lib"),
            Path.of("../app/build/install/edx-studio/lib"),
            Path.of("lib")
        )) {
            if (Files.isDirectory(candidate)) return candidate;
        }
        return null;
    }

    private ExportReport vpm(Path project, Path output, String namespace) throws IOException {
        String safe = slug(namespace == null ? "edx-studio" : namespace);
        Path stage = Files.createTempDirectory("edx-vpm-");
        try {
            Path packageRoot = stage.resolve(safe);
            Path runtime = packageRoot.resolve("Runtime");
            Files.createDirectories(runtime);
            String packageJson = "{\n  \"name\": \"" + safe + "\",\n  \"displayName\": \"EDX Studio Export\",\n  \"version\": \"0.5.1\",\n  \"unity\": \"2022.3\",\n  \"description\": \"RBIScript export generated offline by EDX-Studio\",\n  \"dependencies\": { \"com.vrchat.worlds\": \"3.5.0\" }\n}\n";
            Files.writeString(packageRoot.resolve("package.json"), packageJson);
            List<String> diagnostics = new ArrayList<>();
            int scriptIndex = 0;
            try (var files = Files.walk(project)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    String relative = project.relativize(file).toString().replace('\\', '/');
                    String lower = file.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (lower.endsWith(".rbis")) {
                        String source = Files.readString(file);
                        Matcher matcher = Pattern.compile("\\bfn\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\(").matcher(source);
                        StringBuilder methods = new StringBuilder();
                        while (matcher.find()) {
                            methods.append("    public void ").append(matcher.group(1))
                                .append("() { /* Requires manual UdonSharp binding. */ }\n");
                        }
                        if (methods.length() > 0) {
                            String className = "RbiBehaviour" + (scriptIndex++);
                            Path cs = runtime.resolve(className + ".cs");
                            Files.writeString(cs,
                                "using UdonSharp;\nusing UnityEngine;\n\n// Function signatures exported from "
                                    + relative + ". Verify and bind behavior before use.\npublic class "
                                    + className + " : UdonSharpBehaviour {\n" + methods + "}\n");
                            writeMeta(cs);
                            diagnostics.add(relative + ": signatures exported; manual UdonSharp binding is required because RBIScript body semantics are not translated.");
                        }
                    } else if (lower.endsWith(".obj") || lower.endsWith(".json") || lower.endsWith(".png")) {
                        Path copy = packageRoot.resolve("Assets/EDXStudio").resolve(relative);
                        Files.createDirectories(copy.getParent());
                        Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
                        writeMeta(copy);
                    }
                }
            }
            Files.writeString(packageRoot.resolve("EXPORT_REPORT.txt"),
                diagnostics.isEmpty() ? "No RBIScript function declarations or supported assets found.\n"
                    : String.join("\n", diagnostics) + "\n");
            zipDirectory(stage, output);
            return report(output, stage, diagnostics);
        } finally {
            deleteQuietly(stage);
        }
    }

    private ExportReport steam(Path project, Path output, String appId, Map<String, Path> builds) throws IOException {
        if (appId == null || !appId.matches("[1-9][0-9]{0,10}")) {
            throw new IllegalArgumentException("Provide the actual numeric Steam App ID; no ID is generated for you");
        }
        Path stage = Files.createTempDirectory("edx-steam-");
        try {
            Path content = stage.resolve("content");
            Path linux = content.resolve("linux_x64"), windows = content.resolve("win_x64"), mac = content.resolve("osx");
            Map<String, Path> targets = Map.of("linux_x64", linux, "win_x64", windows, "osx", mac);
            List<String> diagnostics = new ArrayList<>();
            for (var entry : targets.entrySet()) {
                Path source = builds.get(entry.getKey());
                if (source == null || !Files.isDirectory(source)) {
                    diagnostics.add("Missing prebuilt " + entry.getKey() + " payload; supply it before upload.");
                    continue;
                }
                copyTree(source, entry.getValue());
            }
            new CrateProjectManager().packCrate(project, stage.resolve("project.rbicrate"));
            Files.writeString(stage.resolve("steam_appid.txt"), appId + "\n");
            Files.writeString(stage.resolve("app_build.vdf"),
                "\"AppBuild\"\n{\n  \"AppID\" \"" + appId + "\"\n  \"Desc\" \"EDX-Studio generated staging bundle\"\n  \"ContentRoot\" \"content\"\n  \"BuildOutput\" \"output\"\n  \"Depots\" { }\n}\n");
            zipDirectory(stage, output);
            return report(output, stage, diagnostics);
        } finally {
            deleteQuietly(stage);
        }
    }

    private static void writeMeta(Path file) throws IOException {
        String guid = sha256(Files.readAllBytes(file)).substring(0, 32);
        String unity = guid.substring(0, 8) + "-" + guid.substring(8, 12) + "-" + guid.substring(12, 16) + "-"
            + guid.substring(16, 20) + "-" + guid.substring(20);
        Files.writeString(Path.of(file + ".meta"), "fileFormatVersion: 2\nguid: " + unity + "\n");
    }

    private static ExportReport report(Path output, Path stage, List<String> diagnostics) throws IOException {
        List<String> names;
        try (var s = Files.walk(stage)) {
            names = s.filter(Files::isRegularFile).map(p -> stage.relativize(p).toString().replace('\\', '/')).sorted().toList();
        }
        return new ExportReport(output, names, diagnostics);
    }

    private static void copyTree(Path source, Path target) throws IOException {
        try (var files = Files.walk(source)) {
            for (Path p : files.toList()) {
                Path out = target.resolve(source.relativize(p));
                if (Files.isDirectory(p)) Files.createDirectories(out);
                else {
                    Files.createDirectories(out.getParent());
                    Files.copy(p, out, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void zipDirectory(Path directory, Path output) throws IOException {
        Path absolute = output.toAbsolutePath();
        Files.createDirectories(absolute.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(absolute));
             var files = Files.walk(directory)) {
            for (Path p : files.filter(Files::isRegularFile).sorted().toList()) {
                zip.putNextEntry(new ZipEntry(directory.relativize(p).toString().replace('\\', '/')));
                Files.copy(p, zip);
                zip.closeEntry();
            }
        }
    }

    private static String slug(String value) {
        String s = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-").replaceAll("^-+|-+$", "");
        if (s.isBlank()) s = "export";
        if (!s.contains(".")) return "com.edx.studio." + s;
        if (!Character.isLetter(s.charAt(0))) throw new IllegalArgumentException("VPM package namespace must begin with a letter");
        return s;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void deleteQuietly(Path dir) {
        try (var s = Files.walk(dir)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) { }
            });
        } catch (IOException ignored) { }
    }
}
