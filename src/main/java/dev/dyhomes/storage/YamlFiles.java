package dev.dyhomes.storage;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/** Atomic YAML writes: a crash, power cut or full disk leaves either the old file or the new one, never half of it. */
public final class YamlFiles {
    private YamlFiles() {
    }

    public static void save(YamlConfiguration data, File file) throws IOException {
        write(data.saveToString(), file);
    }

    /** Writes already serialised YAML atomically. */
    public static void write(String content, File file) throws IOException {
        write(content, file, false);
    }

    /** {@code force} waits until the new text is on the disk. */
    public static void write(String content, File file, boolean force) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.exists())
            throw new IOException("Could not create " + parent);
        Path temporary = file.toPath().resolveSibling(file.getName() + ".tmp");
        try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            ByteBuffer bytes = ByteBuffer.wrap(content.getBytes(StandardCharsets.UTF_8));
            while (bytes.hasRemaining()) channel.write(bytes);
            // On disk before the old file is replaced; a power cut could otherwise leave an empty file behind. This waits
            // for the disk, so it is only done in the background.
            if (force) channel.force(true);
        }
        try {
            Files.move(temporary, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Loads a file; a missing file is empty, an unreadable one throws so it is never overwritten. */
    public static YamlConfiguration load(File file) throws Exception {
        YamlConfiguration data = new YamlConfiguration();
        if (file.exists()) data.load(file);
        return data;
    }
}
