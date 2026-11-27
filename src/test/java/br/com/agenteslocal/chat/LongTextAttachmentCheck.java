package br.com.agenteslocal.chat;

import br.com.agenteslocal.knowledge.KnowledgeService;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

public final class LongTextAttachmentCheck {
    public static void main(String[] args) throws Exception {
        check(!LongTextAttachment.shouldAttach("a".repeat(3_999)));
        check(LongTextAttachment.shouldAttach("a".repeat(4_000)));

        Path directory = Files.createTempDirectory("maestro-long-text-");
        Path generated = directory.resolve(UUID.randomUUID() + "_" + LongTextAttachment.filename());
        Path regular = directory.resolve("documento.txt");
        String content = "a".repeat(18_000) + "FIM_DO_TEXTO";
        try {
            Files.writeString(generated, content, StandardCharsets.UTF_8);
            Files.writeString(regular, content, StandardCharsets.UTF_8);
            check(LongTextAttachment.isGenerated(generated));
            check(!LongTextAttachment.isGenerated(regular));
            KnowledgeService knowledge = new KnowledgeService();
            check(knowledge.attachmentText(List.of(generated.toString())).contains("FIM_DO_TEXTO"));
            check(!knowledge.attachmentText(List.of(regular.toString())).contains("FIM_DO_TEXTO"));
        } finally {
            Files.deleteIfExists(generated);
            Files.deleteIfExists(regular);
            Files.deleteIfExists(directory);
        }
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Falha ao verificar anexo de texto longo");
    }
}
