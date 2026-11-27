package br.com.agenteslocal.data;

import br.com.agenteslocal.model.WorkspaceData;

import java.nio.file.Files;
import java.nio.file.Path;

public final class ProjectDeletionCheck {
    public static void main(String[] args) throws Exception {
        Path temporary = Files.createTempDirectory("maestro-project-delete-");
        Path home = temporary.resolve("app-data");
        Path linkedFolder = temporary.resolve("linked-project");
        Files.createDirectories(linkedFolder);
        Path original = Files.writeString(linkedFolder.resolve("important.txt"), "preserve");
        WorkspaceRepository repository = new WorkspaceRepository(home);
        String projectId = WorkspaceData.id();
        String anotherProjectId = WorkspaceData.id();
        Path attachment = repository.storeAttachment(projectId, original);
        Path knowledge = repository.storeKnowledge(projectId, original);
        Path otherAttachment = repository.storeAttachment(anotherProjectId, original);
        repository.deleteProjectData(projectId);
        if (Files.exists(attachment) || Files.exists(knowledge))
            throw new AssertionError("As cópias do Maestro permaneceram após a exclusão.");
        if (!Files.readString(original).equals("preserve"))
            throw new AssertionError("A pasta vinculada foi modificada.");
        if (!Files.exists(otherAttachment))
            throw new AssertionError("Os dados de outro projeto foram apagados.");
        try {
            repository.deleteProjectData("../linked-project");
            throw new AssertionError("Um identificador inválido foi aceito.");
        } catch (java.io.IOException expected) {
            if (!Files.exists(original)) throw new AssertionError("A pasta vinculada foi modificada.");
        }
    }
}
