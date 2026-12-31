package zes.grh.ui.launcher;

import java.util.Collections;
import java.util.List;

/** Top-level group in the backup selection tree. */
public final class BackupGroup {
    public final String id;
    public final int title;
    public final List<BackupLeaf> leaves;

    public BackupGroup(String id, int title, List<BackupLeaf> leaves) {
        this.id = id;
        this.title = title;
        this.leaves = leaves != null ? Collections.unmodifiableList(leaves) : Collections.<BackupLeaf>emptyList();
    }
}
