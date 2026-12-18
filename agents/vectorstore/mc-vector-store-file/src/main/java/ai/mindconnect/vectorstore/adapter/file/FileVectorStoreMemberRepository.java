package ai.mindconnect.vectorstore.adapter.file;

import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.port.out.VectorStoreMemberRepository;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** What each store of a namespace lists, one JSON array per store under {@code vector-stores/memberDirectory}. */
public final class FileVectorStoreMemberRepository implements VectorStoreMemberRepository {

    private final JsonDirectory<List<EntityRef>> memberDirectory;

    FileVectorStoreMemberRepository(JsonDirectory<List<EntityRef>> memberDirectory) {
        this.memberDirectory = memberDirectory;
    }

    @Override
    public List<EntityRef> findAll(String store) {
        return memberDirectory.findById(store).orElse(List.of());
    }

    @Override
    public List<String> findStores(EntityRef member) {
        return memberDirectory.keys().stream()
                .filter(store -> memberDirectory.findById(store).orElse(List.of()).contains(member))
                .toList();
    }

    @Override
    public void save(String store, EntityRef member) {
        Path file = memberDirectory.fileOf(store);
        JsonDirectory.locked(file, () -> {
            List<EntityRef> listed = new ArrayList<>(memberDirectory.read(file).orElse(List.of()));
            if (!listed.contains(member)) {
                listed.add(member);
                memberDirectory.write(file, listed);
            }
            return null;
        });
    }

    @Override
    public void delete(String store, EntityRef member) {
        Path file = memberDirectory.fileOf(store);
        JsonDirectory.locked(file, () -> {
            List<EntityRef> listed = new ArrayList<>(memberDirectory.read(file).orElse(List.of()));
            if (listed.remove(member)) {
                memberDirectory.write(file, listed);
            }
            return null;
        });
    }

    @Override
    public void deleteAll(String store) {
        memberDirectory.deleteById(store);
    }
}
