package br.com.agenteslocal.mobile;

import com.google.gson.Gson;
import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Crypt32Util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Per-computer remote setup. The account password is never saved. */
public final class FirebaseRemoteSettings {
    private final Path file;
    private final Path legacyFile;
    private String apiKey = "";
    private String projectId = "";
    private String ownerUid = "";
    private String pairingKey = "";
    private String refreshToken = "";

    private FirebaseRemoteSettings(Path home) {
        this.file = home.resolve("firebase-remote.dpapi");
        this.legacyFile = home.resolve("firebase-remote.json");
    }

    public static FirebaseRemoteSettings load(Path home) throws IOException {
        if (!Platform.isWindows()) {
            throw new IOException("O acesso remoto via Firebase requer o armazenamento de credenciais do Windows.");
        }
        Files.createDirectories(home);
        FirebaseRemoteSettings settings = new FirebaseRemoteSettings(home);
        boolean encrypted = Files.isRegularFile(settings.file);
        Path source = encrypted ? settings.file : settings.legacyFile;
        if (Files.isRegularFile(source)) {
            try {
                String json;
                if (encrypted) {
                    byte[] protectedBytes = Base64.getDecoder().decode(Files.readString(source, StandardCharsets.US_ASCII));
                    byte[] clear = Crypt32Util.cryptUnprotectData(protectedBytes);
                    try { json = new String(clear, StandardCharsets.UTF_8); }
                    finally { Arrays.fill(clear, (byte) 0); }
                } else json = Files.readString(source, StandardCharsets.UTF_8);
                Saved saved = new Gson().fromJson(json, Saved.class);
                if (saved == null) throw new IOException("Configuração remota inválida.");
                settings.apiKey = value(saved.apiKey());
                settings.projectId = value(saved.projectId());
                settings.ownerUid = value(saved.ownerUid());
                settings.pairingKey = value(saved.pairingKey());
                settings.refreshToken = value(saved.refreshToken());
            } catch (RuntimeException error) { throw new IOException("Configuração remota inválida.", error); }
        }
        if (settings.pairingKey.isBlank()) {
            settings.pairingKey = RemoteCrypto.newKey();
            settings.save();
        }
        if (Files.isRegularFile(settings.legacyFile)) {
            settings.save();
            Files.delete(settings.legacyFile);
        }
        return settings;
    }

    public synchronized boolean configured() {
        return !apiKey.isBlank() && !projectId.isBlank() && !ownerUid.isBlank();
    }
    public synchronized boolean signedIn() { return configured() && !refreshToken.isBlank(); }
    public synchronized String projectId() { return projectId; }
    public synchronized String pairingKey() { return pairingKey; }
    public synchronized String refreshToken() { return refreshToken; }

    public synchronized FirebaseRemoteClient.Config clientConfig() {
        return new FirebaseRemoteClient.Config(apiKey, projectId, ownerUid);
    }

    public synchronized void importWebConfig(Path selectedFile) throws IOException {
        if (!Files.isRegularFile(selectedFile) || Files.size(selectedFile) > 20_000)
            throw new IOException("Selecione o arquivo firebase-config.local.ts do projeto mobile.");
        String text = Files.readString(selectedFile, StandardCharsets.UTF_8);
        String newApiKey = property(text, "apiKey");
        String newProjectId = property(text, "projectId");
        String newOwnerUid = property(text, "ownerUid");
        new FirebaseRemoteClient.Config(newApiKey, newProjectId, newOwnerUid);
        boolean accountChanged = !apiKey.equals(newApiKey) || !projectId.equals(newProjectId)
                || (!ownerUid.isBlank() && !ownerUid.equals(newOwnerUid));
        apiKey = newApiKey;
        projectId = newProjectId;
        ownerUid = newOwnerUid;
        if (accountChanged) refreshToken = "";
        save();
    }

    public synchronized void setRefreshToken(String next) throws IOException {
        refreshToken = value(next);
        save();
    }

    public synchronized void clearLogin() throws IOException {
        refreshToken = "";
        save();
    }

    private synchronized void save() throws IOException {
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        byte[] clear = new Gson().toJson(new Saved(apiKey, projectId, ownerUid, pairingKey, refreshToken))
                .getBytes(StandardCharsets.UTF_8);
        try {
            byte[] protectedBytes = Crypt32Util.cryptProtectData(clear);
            Files.writeString(temporary, Base64.getEncoder().encodeToString(protectedBytes),
                    StandardCharsets.US_ASCII);
            try { Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException error) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (RuntimeException error) {
            throw new IOException("Não foi possível proteger a configuração remota no Windows.", error);
        } finally {
            Arrays.fill(clear, (byte) 0);
            Files.deleteIfExists(temporary);
        }
    }

    private static String property(String text, String name) throws IOException {
        Pattern pattern = Pattern.compile("(?m)^\\s*" + Pattern.quote(name) + "\\s*:\\s*['\"]([^'\"]+)['\"]");
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) throw new IOException("Campo " + name + " não encontrado no arquivo Firebase.");
        return matcher.group(1);
    }

    private static String value(String input) { return input == null ? "" : input; }

    private record Saved(String apiKey, String projectId, String ownerUid,
                         String pairingKey, String refreshToken) { }
}
