package br.com.agenteslocal.files;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ProjectFileEditorCheck {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("maestro-editor-check-");
        ProjectFileEditor editor = new ProjectFileEditor();
        Path source = root.resolve("source.ts");
        Files.writeString(source, "\uFEFFconst a = 1;\r\nconst b = 2;\r\n", StandardCharsets.UTF_8);

        ProjectFileEditor.Document document = editor.open(root, "source.ts");
        assertText("const a = 1;\nconst b = 2;\n", document.text());
        if (document.dirty()) throw new AssertionError("Abrir um arquivo CRLF não pode marcá-lo como alterado.");
        document.edit("const a = 3;\nconst b = 2;\n");
        document.save();
        assertText("\uFEFFconst a = 3;\r\nconst b = 2;\r\n", Files.readString(source));
        if (document.dirty()) throw new AssertionError("O arquivo continuou marcado como alterado após salvar.");

        document.edit("const a = 4;\n");
        Files.writeString(source, "Alterado por outro processo");
        expectFailure(document::save, "alterado externamente");
        assertText("Alterado por outro processo", Files.readString(source));

        expectFailure(() -> editor.open(root, "../fora.txt"), "caminho fora do projeto");
        Path binary = root.resolve("image.png");
        Files.write(binary, new byte[]{1, 0, 2});
        expectFailure(() -> editor.open(root, "image.png"), "arquivo binário");
        Path invalid = root.resolve("legacy.txt");
        Files.write(invalid, new byte[]{(byte) 0xC3, 0x28});
        expectFailure(() -> editor.open(root, "legacy.txt"), "arquivo sem UTF-8");
    }

    private static void assertText(String expected, String actual) {
        if (!expected.equals(actual)) throw new AssertionError("Conteúdo inesperado: " + actual);
    }

    private static void expectFailure(Checked action, String caseName) throws Exception {
        try {
            action.run();
            throw new AssertionError("O editor aceitou " + caseName + ".");
        } catch (IOException expected) {
            // O caso deve ser rejeitado pelo editor.
        }
    }

    private interface Checked { void run() throws Exception; }
}
