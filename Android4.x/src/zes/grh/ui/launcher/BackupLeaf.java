package zes.grh.ui.launcher;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Single leaf entry in the backup selection tree. */
public final class BackupLeaf {
    public final String id;
    public final int title;
    public final List<String> keys;
    public final Set<BackupAsset> assets;
    public final boolean sensitive;
    public final String section;

    public BackupLeaf(String id, int title, List<String> keys, Set<BackupAsset> assets, boolean sensitive, String section) {
        this.id = id;
        this.title = title;
        this.keys = keys != null ? Collections.unmodifiableList(keys) : Collections.<String>emptyList();
        this.assets = assets != null && !assets.isEmpty()
            ? Collections.unmodifiableSet(new LinkedHashSet<BackupAsset>(assets))
            : Collections.<BackupAsset>emptySet();
        this.sensitive = sensitive;
        this.section = section;
    }

    public BackupLeaf withId(String newId) {
        return new BackupLeaf(newId, title, keys, assets, sensitive, section);
    }

    public BackupLeaf withSingleKey(String newId, String key, String newSection, boolean newSensitive) {
        return new BackupLeaf(newId, title, Collections.singletonList(key), assets, newSensitive, newSection);
    }
}
