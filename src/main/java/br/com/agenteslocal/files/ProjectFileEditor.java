package br.com.agenteslocal.files;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

/** Opens UTF-8 project files and rejects saves when the disk version changed meanwhile. */
public final class ProjectFileEditor {
    public static final long MAX_BYTES = 2_000_000;

    public static final class Document {
        private final Path root;
        private final Path file;
        private final String relativePath;
        private final String lineEnding;
        private final boolean byteOrderMark;
        private byte[] diskBytes;
        private String savedText;
        private String text;

        private Document(Path root, Path file, String relativePath, byte[] bytes, String text,
                         String lineEnding, boolean byteOrderMark) {
            this.root = root;
            this.file = file;
            this.relativePath = relativePath;
            this.lineEnding = lineEnding;
            this.byteOrderMark = byteOrderMark;
            this.diskBytes = bytes;
            this.savedText = text;
            this.text = text;
        }

        public String path() { return relativePath; }
        public String text() { return text; }
        public boolean dirty() { return !text.equals(savedText); }
        public void edit(String value) { text = value; }

        public void save() throws IOException {
            if (!dirty()) return;
            if (!file.toRealPath().equals(file) || !file.startsWith(root))
                throw new IOException("O arquivo saiu da pasta do projeto. Reabra-o antes de salvar.");
            if (Files.size(file) > MAX_BYTES)
                throw new IOException("O arquivo mudou e agora excede 2 MB. Reabra-o antes de salvar.");
            if (!Arrays.equals(Files.readAllBytes(file), diskBytes))
                throw new IOException("O arquivo mudou no disco desde que foi aberto. Reabra-o antes de salvar para não apagar alterações de outro processo.");
            String output = text.replace("\n", lineEnding);
            if (byteOrderMark) output = "\uFEFF" + output;
            byte[] updated = output.getBytes(StandardCharsets.UTF_8);
            if (updated.length > MAX_BYTES) throw new IOException("O arquivo ultrapassa o limite de 2 MB do editor.");
            Path temporary = Files.createTempFile(file.getParent(), ".maestro-save-", ".tmp");
            try {
                Files.write(temporary, updated);
                try {
                    Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException error) {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                }
                diskBytes = updated;
                savedText = text;
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
    }

    public Document open(Path projectFolder, String relativePath) throws IOException {
        Path root = projectFolder.toRealPath();
        Path relative = Path.of(relativePath);
        if (relative.isAbsolute() || relativePath.isBlank()) throw new IOException("Caminho inválido.");
        Path candidate = root.resolve(relative).normalize();
        if (!candidate.startsWith(root) || !Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Arquivo fora da pasta do projeto ou indisponível.");
        Path file = candidate.toRealPath();
        if (!file.startsWith(root)) throw new IOException("Arquivo fora da pasta do projeto.");
        if (Files.size(file) > MAX_BYTES) throw new IOException("O arquivo é grande demais para editar (limite de 2 MB).");
        byte[] bytes = Files.readAllBytes(file);
        for (byte value : bytes) if (value == 0) throw new IOException("Arquivo binário: edição de texto indisponível.");
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException error) {
            throw new IOException("O arquivo não está em UTF-8 e não pode ser editado com segurança.", error);
        }
        boolean byteOrderMark = text.startsWith("\uFEFF");
        if (byteOrderMark) text = text.substring(1);
        String lineEnding = text.contains("\r\n") ? "\r\n" : text.contains("\r") ? "\r" : "\n";
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        return new Document(root, file, relativePath, bytes, text, lineEnding, byteOrderMark);
    }
}
