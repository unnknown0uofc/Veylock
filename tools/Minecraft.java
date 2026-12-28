// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

public final class Minecraft {
    private static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static final Map<String, String> PRIMITIVES = Map.of("void", "V", "boolean", "Z", "byte", "B", "char", "C", "short", "S",
            "int", "I", "long", "J", "float", "F", "double", "D");
    private static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();

    private record Member(String type, String name, List<String> args, String official) {
    }

    private record Type(String named, String official, List<Member> fields, List<Member> methods) {
    }

    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]);
        String version = args[1];
        Path intermediary = args.length > 2 && !args[2].equals("-") ? Path.of(args[2]) : null;
        Path mcp = args.length > 3 ? Path.of(args[3]) : null;
        Files.createDirectories(dir.resolve("lib"));
        String about = text(MANIFEST);
        Matcher entry = Pattern.compile("\\{\"id\": ?\"" + Pattern.quote(version) + "\".*?\"url\": ?\"([^\"]+)\".*?\"sha1\": ?\"([0-9a-f]{40})\"").matcher(about);
        if (!entry.find()) throw new IOException("Minecraft " + version + " is not in the official list");
        String details = new String(download(entry.group(1), entry.group(2)), StandardCharsets.UTF_8);
        byte[] server = artifact(details, "server");
        unpack(server, dir);
        if (intermediary == null) return;
        List<Type> types = types(new String(artifact(details, "server_mappings"), StandardCharsets.UTF_8));
        Files.write(dir.resolve("names.tiny"), names(types, intermediary, mcp), StandardCharsets.UTF_8);
    }

    private static byte[] artifact(String details, String kind) throws Exception {
        Matcher m = Pattern.compile("\"" + kind + "\": ?\\{\"sha1\": ?\"([0-9a-f]{40})\", ?\"size\": ?\\d+, ?\"url\": ?\"([^\"]+)\"").matcher(details);
        if (!m.find()) throw new IOException("no " + kind + " for this version");
        return download(m.group(2), m.group(1));
    }

    private static String text(String url) throws Exception {
        return new String(get(url), StandardCharsets.UTF_8);
    }

    private static byte[] get(String url) throws Exception {
        HttpResponse<byte[]> r = HTTP.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) throw new IOException(url + " answered " + r.statusCode());
        return r.body();
    }

    private static byte[] download(String url, String sha1) throws Exception {
        byte[] data = get(url);
        String found = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
        if (!found.equals(sha1)) throw new IOException(url + " has a wrong checksum");
        return data;
    }

    private static void unpack(byte[] server, Path dir) throws IOException {
        boolean bundle = false;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(server))) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                String name = e.getName();
                if (!name.endsWith(".jar")) continue;
                if (name.startsWith("META-INF/versions/")) {
                    Files.write(dir.resolve("official.jar"), zip.readAllBytes());
                    bundle = true;
                } else if (name.startsWith("META-INF/libraries/")) {
                    Files.write(dir.resolve("lib").resolve(name.substring(name.lastIndexOf('/') + 1)), zip.readAllBytes());
                }
            }
        }
        if (!bundle) Files.write(dir.resolve("official.jar"), server);
    }

    private static List<Type> types(String table) {
        List<Type> out = new ArrayList<>();
        Type at = null;
        for (String line : table.split("\n")) {
            line = line.stripTrailing();
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] sides = line.strip().split(" -> ");
            if (!line.startsWith(" ")) {
                at = new Type(sides[0].replace('.', '/'), sides[1].replace(":", "").replace('.', '/'), new ArrayList<>(), new ArrayList<>());
                out.add(at);
                continue;
            }
            String signature = sides[0].replaceFirst("^\\d+:\\d+:", "").replaceFirst(":\\d+(:\\d+)?$", "");
            int space = signature.indexOf(' ');
            String type = signature.substring(0, space);
            String rest = signature.substring(space + 1);
            int open = rest.indexOf('(');
            if (open < 0) {
                at.fields.add(new Member(type, rest, List.of(), sides[1]));
            } else {
                String inside = rest.substring(open + 1, rest.length() - 1);
                at.methods.add(new Member(type, rest.substring(0, open), inside.isEmpty() ? List.of() : List.of(inside.split(",")), sides[1]));
            }
        }
        return out;
    }

    private static String descriptor(String type, Map<String, String> official) {
        StringBuilder out = new StringBuilder();
        String t = type;
        while (t.endsWith("[]")) {
            out.append('[');
            t = t.substring(0, t.length() - 2);
        }
        if (PRIMITIVES.containsKey(t)) return out.append(PRIMITIVES.get(t)).toString();
        t = t.replace('.', '/');
        return out.append('L').append(official.getOrDefault(t, t)).append(';').toString();
    }

    private static String entry(Path zip, String... names) throws IOException {
        try (ZipFile z = new ZipFile(zip.toFile())) {
            for (String name : names) {
                ZipEntry e = z.getEntry(name);
                if (e == null) continue;
                try (InputStream in = z.getInputStream(e)) {
                    return new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        throw new IOException(zip + " does not contain " + String.join(" or ", names));
    }

    private static List<String> names(List<Type> types, Path intermediary, Path mcp) throws IOException {
        Map<String, String> official = new HashMap<>();
        for (Type t : types) official.put(t.named, t.official);
        Map<String, String> fabric = new HashMap<>();
        String at = "";
        for (String line : entry(intermediary, "mappings/mappings.tiny").split("\n")) {
            String[] p = line.split("\t");
            if (p[0].equals("c")) {
                at = p[1];
                fabric.put(at, p[2]);
            } else if (p.length == 5 && p[0].isEmpty()) {
                fabric.put(at + " " + p[1] + " " + p[3] + " " + p[2], p[4]);
            }
        }
        Map<String, String> forge = new LinkedHashMap<>();
        if (mcp != null) {
            for (String line : entry(mcp, "config/joined.tsrg").split("\n")) {
                if (line.startsWith("tsrg2") || line.startsWith("\t\t") || line.isBlank()) continue;
                String[] p = line.strip().split(" ");
                if (!line.startsWith("\t")) {
                    at = p[0];
                    forge.put(at, p[1]);
                } else if (p.length >= 3 && p[1].startsWith("(")) {
                    forge.put(at + " m " + p[0] + " " + p[1], p[2]);
                } else {
                    forge.put(at + " f " + p[0], p[1]);
                }
            }
        }
        boolean numbered = forge.values().stream().anyMatch(v -> v.startsWith("net/minecraft/src/C_"));
        List<String> out = new ArrayList<>();
        out.add("tiny\t2\t0\tofficial\tnamed\tintermediary\tsrg");
        for (Type t : types) {
            String o = t.official;
            out.add(String.join("\t", "c", o, t.named, fabric.getOrDefault(o, o), numbered ? t.named : forge.getOrDefault(o, t.named)));
            for (Member f : t.fields) {
                String d = descriptor(f.type, official);
                String same = f.official.equals(f.name) ? f.official : f.name;
                out.add(String.join("\t", "", "f", d, f.official, f.name, fabric.getOrDefault(o + " f " + f.official + " " + d, same), forge.getOrDefault(o + " f " + f.official, same)));
            }
            for (Member m : t.methods) {
                if (m.name.startsWith("<")) continue;
                StringBuilder d = new StringBuilder("(");
                for (String a : m.args) d.append(descriptor(a, official));
                String full = d.append(')').append(descriptor(m.type, official)).toString();
                String same = m.official.equals(m.name) ? m.official : m.name;
                out.add(String.join("\t", "", "m", full, m.official, m.name, fabric.getOrDefault(o + " m " + m.official + " " + full, same), forge.getOrDefault(o + " m " + m.official + " " + full, same)));
            }
        }
        return out;
    }
}
