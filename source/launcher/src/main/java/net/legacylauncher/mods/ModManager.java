package net.legacylauncher.mods;

import net.legacylauncher.mods.ModrinthClient.Dependency;
import net.legacylauncher.mods.ModrinthClient.ProjectVersion;
import net.legacylauncher.mods.ModrinthClient.VersionFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;

/**
 * Manages the mods folder of a game directory: lists, enables, disables, removes
 * and installs Modrinth mods together with their required dependencies.
 */
public final class ModManager {
    public static final String JAR_EXTENSION = ".jar";
    public static final String DISABLED_SUFFIX = ".disabled";

    private ModManager() {
    }

    public static File getModsDir(File gameDir) {
        return new File(gameDir, "mods");
    }

    public static final class LocalMod {
        private final File file;

        public LocalMod(File file) {
            this.file = file;
        }

        public File getFile() {
            return file;
        }

        public boolean isEnabled() {
            return file.getName().endsWith(JAR_EXTENSION);
        }

        public String getName() {
            String name = file.getName();
            return name.endsWith(DISABLED_SUFFIX) ? name.substring(0, name.length() - DISABLED_SUFFIX.length()) : name;
        }

        @Override
        public String toString() {
            return getName();
        }
    }

    /**
     * @return all mod jars (enabled and disabled) of the folder, sorted by name; empty if the folder is missing
     */
    public static List<LocalMod> listMods(File modsDir) {
        List<LocalMod> result = new ArrayList<>();
        File[] files = modsDir.listFiles();
        if (files != null) {
            for (File file : files) {
                String name = file.getName();
                if (file.isFile() && (name.endsWith(JAR_EXTENSION) || name.endsWith(JAR_EXTENSION + DISABLED_SUFFIX))) {
                    result.add(new LocalMod(file));
                }
            }
        }
        Collections.sort(result, new Comparator<LocalMod>() {
            @Override
            public int compare(LocalMod a, LocalMod b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        return result;
    }

    public static void setEnabled(LocalMod mod, boolean enabled) throws IOException {
        if (mod.isEnabled() == enabled) {
            return;
        }
        File target = new File(mod.getFile().getParentFile(),
                enabled ? mod.getName() : mod.getName() + DISABLED_SUFFIX);
        Files.move(mod.getFile().toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    public static void remove(LocalMod mod) throws IOException {
        Files.delete(mod.getFile().toPath());
    }

    /**
     * Resolves the newest compatible version of the project and all its required dependencies.
     * Nothing is downloaded here, so a missing dependency fails before any file is written.
     *
     * @throws IOException if the project or a required dependency has no compatible version
     */
    public static List<ProjectVersion> resolve(ModrinthClient client, String projectId,
                                               String gameVersion, String loader) throws IOException {
        ProjectVersion root = firstVersion(client, projectId, gameVersion, loader);
        if (root == null) {
            throw new IOException("No compatible version for project " + projectId);
        }

        List<ProjectVersion> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Deque<ProjectVersion> queue = new LinkedList<>();
        queue.add(root);
        seen.add(root.project_id);

        while (!queue.isEmpty()) {
            ProjectVersion current = queue.poll();
            result.add(current);

            for (Dependency dependency : current.dependencies) {
                if (!"required".equals(dependency.dependency_type)) {
                    continue;
                }

                ProjectVersion resolved;
                if (dependency.version_id != null) {
                    resolved = client.getVersion(dependency.version_id);
                } else if (dependency.project_id != null) {
                    resolved = firstVersion(client, dependency.project_id, gameVersion, loader);
                } else {
                    continue;
                }

                if (resolved == null) {
                    throw new IOException("No compatible version for dependency " + dependency.project_id);
                }
                if (seen.add(resolved.project_id)) {
                    queue.add(resolved);
                }
            }
        }
        return result;
    }

    /**
     * Installs the project with its required dependencies into the mods folder.
     * Files that already exist (enabled or disabled) are skipped.
     *
     * @return the names of the newly downloaded files
     */
    public static List<String> install(ModrinthClient client, String projectId, String gameVersion,
                                       String loader, File modsDir) throws IOException {
        List<ProjectVersion> versions = resolve(client, projectId, gameVersion, loader);
        if (!modsDir.isDirectory() && !modsDir.mkdirs()) {
            throw new IOException("Cannot create " + modsDir);
        }

        List<String> installed = new ArrayList<>();
        for (ProjectVersion version : versions) {
            VersionFile file = version.getPrimaryFile();
            if (file == null) {
                throw new IOException("No file for version " + version.id);
            }

            String name = new File(file.filename).getName();
            File target = new File(modsDir, name);
            if (target.exists() || new File(modsDir, name + DISABLED_SUFFIX).exists()) {
                continue;
            }

            download(client, file, target);
            installed.add(name);
        }
        return installed;
    }

    private static ProjectVersion firstVersion(ModrinthClient client, String projectId,
                                               String gameVersion, String loader) throws IOException {
        List<ProjectVersion> versions = client.getVersions(projectId, gameVersion, loader);
        return versions.isEmpty() ? null : versions.get(0);
    }

    private static void download(ModrinthClient client, VersionFile file, File target) throws IOException {
        File part = new File(target.getParentFile(), target.getName() + ".part");
        MessageDigest sha1 = null;
        try {
            sha1 = MessageDigest.getInstance("SHA-1");
        } catch (java.security.NoSuchAlgorithmException ignored) {
            // checksum verification is optional
        }

        try (InputStream in = client.download(file.url); OutputStream out = new FileOutputStream(part)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                if (sha1 != null) {
                    sha1.update(buffer, 0, read);
                }
            }
        } catch (IOException e) {
            Files.deleteIfExists(part.toPath());
            throw e;
        }

        String expected = file.getSha1();
        if (sha1 != null && expected != null && !expected.equalsIgnoreCase(toHex(sha1.digest()))) {
            Files.deleteIfExists(part.toPath());
            throw new IOException("Checksum mismatch for " + file.filename);
        }
        Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            builder.append(String.format("%02x", b & 0xFF));
        }
        return builder.toString();
    }
}
