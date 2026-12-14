package net.legacylauncher.mods;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import net.legacylauncher.util.U;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Minimal client for the public Modrinth API (v2).
 */
public final class ModrinthClient {
    public static final String BASE_URL = "https://api.modrinth.com/v2/";
    public static final String USER_AGENT = "LegacyLauncher/1.0 (https://github.com/Legacy-Launcher)";
    public static final int SEARCH_LIMIT = 30;

    private static final Gson GSON = new Gson();

    public static final class GameVersion {
        public String version;
        public String version_type;
    }

    public static final class SearchHit {
        public String project_id;
        public String slug;
        public String title;
        public String description;
        public int downloads;
        public int follows;
        public String icon_url;
        public List<String> categories = Collections.emptyList();

        @Override
        public String toString() {
            return title;
        }
    }

    public static final class SearchResult {
        public List<SearchHit> hits = Collections.emptyList();
        public int total_hits;
    }

    public static final class Dependency {
        public String project_id;
        public String version_id;
        public String dependency_type;
    }

    public static final class VersionFile {
        public String url;
        public String filename;
        public boolean primary;
        public long size;
        public Hashes hashes;

        public String getSha1() {
            return hashes == null ? null : hashes.sha1;
        }
    }

    public static final class Hashes {
        public String sha1;
    }

    public static final class ProjectVersion {
        public String id;
        public String project_id;
        public String version_number;
        public List<Dependency> dependencies = Collections.emptyList();
        public List<VersionFile> files = Collections.emptyList();

        /**
         * @return the file to download: the primary file or the first one
         */
        public VersionFile getPrimaryFile() {
            for (VersionFile file : files) {
                if (file.primary) {
                    return file;
                }
            }
            return files.isEmpty() ? null : files.get(0);
        }
    }

    public List<String> getReleaseGameVersions() throws IOException {
        List<String> result = new ArrayList<>();
        GameVersion[] versions = GSON.fromJson(get("tag/game_version"), GameVersion[].class);
        if (versions != null) {
            for (GameVersion version : versions) {
                if ("release".equals(version.version_type)) {
                    result.add(version.version);
                }
            }
        }
        return result;
    }

    /**
     * @param gameVersion Minecraft version filter, or null for any
     * @param loader      mod loader filter (e.g. "forge"), or null for any
     */
    public SearchResult search(String query, String gameVersion, String loader) throws IOException {
        JsonArray facets = new JsonArray();
        facets.add(single("project_type:mod"));
        if (gameVersion != null) {
            facets.add(single("versions:" + gameVersion));
        }
        if (loader != null) {
            facets.add(single("categories:" + loader));
        }

        String url = "search?query=" + encode(query == null ? "" : query)
                + "&limit=" + SEARCH_LIMIT
                + "&facets=" + encode(facets.toString());
        return GSON.fromJson(get(url), SearchResult.class);
    }

    public List<ProjectVersion> getVersions(String projectId, String gameVersion, String loader) throws IOException {
        StringBuilder url = new StringBuilder("project/").append(encode(projectId)).append("/version");
        String sep = "?";
        if (loader != null) {
            url.append(sep).append("loaders=").append(encode(GSON.toJson(new String[]{loader})));
            sep = "&";
        }
        if (gameVersion != null) {
            url.append(sep).append("game_versions=").append(encode(GSON.toJson(new String[]{gameVersion})));
        }

        ProjectVersion[] versions = GSON.fromJson(get(url.toString()), ProjectVersion[].class);
        return versions == null ? Collections.<ProjectVersion>emptyList() : Arrays.asList(versions);
    }

    public ProjectVersion getVersion(String versionId) throws IOException {
        return GSON.fromJson(get("version/" + encode(versionId)), ProjectVersion.class);
    }

    public InputStream download(String url) throws IOException {
        HttpURLConnection connection = open(url);
        int code = connection.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK) {
            connection.disconnect();
            throw new IOException("HTTP " + code + " for " + url);
        }
        return connection.getInputStream();
    }

    private String get(String path) throws IOException {
        HttpURLConnection connection = open(BASE_URL + path);
        connection.setRequestProperty("Accept", "application/json");
        int code = connection.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK) {
            connection.disconnect();
            throw new IOException("HTTP " + code + " for " + path);
        }
        try (InputStream in = connection.getInputStream()) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) != -1) {
                buffer.write(chunk, 0, read);
            }
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            connection.disconnect();
        }
    }

    private HttpURLConnection open(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestProperty("User-Agent", USER_AGENT);
        connection.setConnectTimeout(U.getConnectionTimeout());
        connection.setReadTimeout(U.getReadTimeout());
        return connection;
    }

    private static JsonArray single(String value) {
        JsonArray array = new JsonArray();
        array.add(value);
        return array;
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
