package br.com.agenteslocal.calendar;

import com.google.gson.Gson;
import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Crypt32Util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/** OAuth sessions stay outside project data and are protected by Windows DPAPI. */
public final class CalendarAccountStore {
    public record Account(String provider, String clientId, String refreshToken,
                          String accountId, boolean canWrite, String clientSecret) {
        public Account(String provider, String clientId, String refreshToken) {
            this(provider, clientId, refreshToken, "", false, "");
        }

        public Account(String provider, String clientId, String refreshToken,
                       String accountId, boolean canWrite) {
            this(provider, clientId, refreshToken, accountId, canWrite, "");
        }
    }

    private final Path file;
    private final Gson gson = new Gson();
    private final Map<String, Account> accounts = new HashMap<>();

    public CalendarAccountStore(Path home) throws IOException {
        if (!Platform.isWindows()) {
            throw new IOException("A agenda requer o armazenamento de credenciais do Windows.");
        }
        file = home.resolve("calendar-accounts.dpapi");
        if (!Files.isRegularFile(file)) return;
        try {
            byte[] protectedBytes = Base64.getDecoder().decode(Files.readString(file, StandardCharsets.US_ASCII));
            byte[] clear = Crypt32Util.cryptUnprotectData(protectedBytes);
            Saved saved = gson.fromJson(new String(clear, StandardCharsets.UTF_8), Saved.class);
            if (saved != null && saved.accounts != null) accounts.putAll(saved.accounts);
            java.util.Arrays.fill(clear, (byte) 0);
        } catch (RuntimeException error) {
            throw new IOException("Não foi possível abrir as contas da agenda neste usuário do Windows.", error);
        }
    }

    public synchronized Account get(String provider) { return accounts.get(provider); }

    public synchronized Map<String, Account> entries() { return Map.copyOf(accounts); }

    public synchronized void put(String key, Account account) throws IOException {
        accounts.put(key, account);
        save();
    }

    public synchronized void put(Account account) throws IOException {
        put(account.provider(), account);
    }

    public synchronized void remove(String provider) throws IOException {
        accounts.remove(provider);
        save();
    }

    private void save() throws IOException {
        Files.createDirectories(file.getParent());
        byte[] clear = gson.toJson(new Saved(accounts)).getBytes(StandardCharsets.UTF_8);
        try {
            byte[] protectedBytes = Crypt32Util.cryptProtectData(clear);
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, Base64.getEncoder().encodeToString(protectedBytes), StandardCharsets.US_ASCII);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (RuntimeException error) {
            throw new IOException("Não foi possível proteger as contas da agenda no Windows.", error);
        } finally {
            java.util.Arrays.fill(clear, (byte) 0);
        }
    }

    private record Saved(Map<String, Account> accounts) { }
}
