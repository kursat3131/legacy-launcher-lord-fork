package net.legacylauncher.ui.scenes;

import lombok.extern.slf4j.Slf4j;
import net.legacylauncher.LegacyLauncher;
import net.legacylauncher.configuration.Configuration;
import net.legacylauncher.minecraft.launcher.MinecraftLauncher;
import net.legacylauncher.mods.ModManager;
import net.legacylauncher.mods.ModManager.LocalMod;
import net.legacylauncher.mods.ModrinthClient;
import net.legacylauncher.mods.ModrinthClient.SearchHit;
import net.legacylauncher.ui.MainPane;
import net.legacylauncher.ui.alert.Alert;
import net.legacylauncher.ui.block.Blocker;
import net.legacylauncher.ui.center.CenterPanel;
import net.legacylauncher.ui.center.CenterPanelTheme;
import net.legacylauncher.ui.images.Images;
import net.legacylauncher.ui.loc.Localizable;
import net.legacylauncher.ui.loc.LocalizableButton;
import net.legacylauncher.ui.loc.LocalizableTextField;
import net.legacylauncher.ui.swing.ScrollPane;
import net.legacylauncher.ui.swing.extended.BorderPanel;
import net.legacylauncher.ui.swing.extended.ExtendedComboBox;
import net.legacylauncher.ui.swing.extended.ExtendedPanel;
import net.legacylauncher.util.SwingUtil;
import net.legacylauncher.util.async.AsyncThread;
import net.minecraft.launcher.updater.LatestVersionSyncInfo;
import net.minecraft.launcher.updater.VersionSyncInfo;
import net.minecraft.launcher.versions.CompleteVersion;
import org.apache.commons.lang3.StringUtils;

import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi;

import javax.imageio.ImageIO;
import javax.imageio.spi.IIORegistry;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URL;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
public class ModManagerScene extends PseudoScene {
    private static final int LIST_WIDTH = 360, MULTIPANE_WIDTH = 420, HEIGHT = 420, GAP = 15;
    static final String BLOCK_REASON = "mods";

    public final InstalledPanel installed;
    public final SearchPanel search;
    final ModrinthClient client = new ModrinthClient();

    public ModManagerScene(MainPane main) {
        super(main);

        this.installed = new InstalledPanel(this);
        installed.setSize(SwingUtil.magnify(new Dimension(LIST_WIDTH, HEIGHT)));
        add(installed);

        this.search = new SearchPanel(this);
        search.setSize(SwingUtil.magnify(new Dimension(MULTIPANE_WIDTH, HEIGHT)));
        add(search);
    }

    @Override
    public void setShown(boolean shown, boolean animate) {
        super.setShown(shown, animate);
        if (shown) {
            installed.refresh();
            search.onShown();
        }
    }

    @Override
    public void onResize() {
        super.onResize();

        int gap = SwingUtil.magnify(GAP),
                width = installed.getWidth() + gap + search.getWidth(),
                hw = getWidth() / 2, y = getHeight() / 2 - SwingUtil.magnify(HEIGHT) / 2;

        search.setLocation(hw - width / 2, y);
        installed.setLocation(search.getX() + search.getWidth() + gap, y);
    }

    @Override
    public void block(Object reason) {
        Blocker.block(installed, reason);
        Blocker.block(search, reason);
    }

    @Override
    public void unblock(Object reason) {
        Blocker.unblock(installed, reason);
        Blocker.unblock(search, reason);
    }

    /**
     * @return the version selected on the main screen, or null if none
     */
    VersionSyncInfo selectedVersion() {
        return getMainPane().defaultScene.loginForm.versions.getVersion();
    }

    /**
     * @return the installed version selected on the main screen, or null if it is not installed
     */
    CompleteVersion selectedComplete() {
        VersionSyncInfo info = selectedVersion();
        return info == null ? null : info.getLocalCompleteVersion();
    }

    /**
     * @return the mods folder of the selected version, or null if it is not installed
     */
    File getModsDir() {
        CompleteVersion complete = selectedComplete();
        if (complete == null) {
            return null;
        }
        Configuration settings = LegacyLauncher.getInstance().getSettings();
        String family = StringUtils.isEmpty(complete.getFamily()) ? "unknown" : complete.getFamily();
        File root = new File(settings.get("minecraft.gamedir"));
        File gameDir = MinecraftLauncher.getGameDir(root, family, complete.getID(), settings.getSeparateDirs());
        return ModManager.getModsDir(gameDir);
    }

    /**
     * @return Minecraft version of the selected version, or null if unknown
     */
    String detectGameVersion() {
        CompleteVersion complete = selectedComplete();
        if (complete != null && StringUtils.isNotEmpty(complete.getInheritsFrom())) {
            return complete.getInheritsFrom();
        }
        VersionSyncInfo info = selectedVersion();
        if (info instanceof LatestVersionSyncInfo) {
            return ((LatestVersionSyncInfo) info).getVersionID();
        }
        return info == null ? null : info.getID();
    }

    /**
     * @return mod loader of the selected version, {@link ModLoader#ANY} if vanilla
     */
    ModLoader detectLoader() {
        CompleteVersion complete = selectedComplete();
        VersionSyncInfo info = selectedVersion();
        String text = (complete == null ? "" : complete.getFamily() + " " + complete.getID())
                + " " + (info == null ? "" : info.getID());
        text = text.toLowerCase(Locale.ROOT);
        if (text.contains("neoforge")) {
            return ModLoader.NEOFORGE;
        } else if (text.contains("forge")) {
            return ModLoader.FORGE;
        } else if (text.contains("fabric")) {
            return ModLoader.FABRIC;
        } else if (text.contains("quilt")) {
            return ModLoader.QUILT;
        }
        return ModLoader.ANY;
    }

    enum ModLoader {
        ANY(null, null), FORGE("forge", "Forge"), NEOFORGE("neoforge", "NeoForge"),
        FABRIC("fabric", "Fabric"), QUILT("quilt", "Quilt");

        final String id;
        final String title;

        ModLoader(String id, String title) {
            this.id = id;
            this.title = title;
        }
    }

    static final class InstalledPanel extends CenterPanel {
        private final ModManagerScene scene;
        private final DefaultListModel<LocalMod> model = new DefaultListModel<>();
        private final JList<LocalMod> list;
        private final LocalizableButton toggle, remove;

        InstalledPanel(ModManagerScene scene) {
            super(DARK_THEME, squareInsets);
            this.scene = scene;

            BorderPanel wrapper = new BorderPanel();
            wrapper.setVgap(5);

            this.list = new JList<>(model);
            list.setCellRenderer(new LocalModRenderer());
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.addListSelectionListener(e -> updateButtons());

            ScrollPane scrollPane = new ScrollPane(list);
            scrollPane.setHBPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            scrollPane.setVBPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
            wrapper.setCenter(scrollPane);

            ExtendedPanel buttons = new ExtendedPanel(new GridLayout(0, 3));

            toggle = new LocalizableButton(Images.getIcon24("eye-slash"), "mods.button.disable");
            toggle.addActionListener(e -> toggleSelected());
            buttons.add(toggle);

            remove = new LocalizableButton(Images.getIcon24("remove"), "mods.button.remove");
            remove.addActionListener(e -> removeSelected());
            buttons.add(remove);

            LocalizableButton back = new LocalizableButton(Images.getIcon24("home"), "mods.button.home");
            back.addActionListener(e -> scene.getMainPane().openDefaultScene());
            buttons.add(back);

            BorderPanel bottom = new BorderPanel();
            bottom.setNorth(buttons);
            bottom.setSouth(messagePanel);
            wrapper.setSouth(bottom);
            add(wrapper);

            updateButtons();
        }

        void refresh() {
            LocalMod selected = list.getSelectedValue();
            model.clear();
            File modsDir = scene.getModsDir();
            if (modsDir == null) {
                setError(Localizable.get("mods.error.not-installed"));
            } else {
                for (LocalMod mod : ModManager.listMods(modsDir)) {
                    model.addElement(mod);
                }
                if (model.isEmpty()) {
                    setMessage("mods.installed.empty");
                } else {
                    setMessage(null);
                }
            }
            if (selected != null && model.contains(selected)) {
                list.setSelectedValue(selected, true);
            }
            updateButtons();
        }

        private void updateButtons() {
            LocalMod mod = list.getSelectedValue();
            boolean has = mod != null;
            toggle.setEnabled(has);
            remove.setEnabled(has);
            if (has && !mod.isEnabled()) {
                toggle.setIcon(Images.getIcon24("eye"));
                toggle.setToolTipText("mods.button.enable");
            } else {
                toggle.setIcon(Images.getIcon24("eye-slash"));
                toggle.setToolTipText("mods.button.disable");
            }
        }

        private void toggleSelected() {
            LocalMod mod = list.getSelectedValue();
            if (mod == null) {
                return;
            }
            try {
                ModManager.setEnabled(mod, !mod.isEnabled());
                setMessage(mod.isEnabled() ? "mods.message.disabled" : "mods.message.enabled", mod.getName());
            } catch (Exception e) {
                log.error("Cannot toggle mod {}", mod.getFile(), e);
                setError(Localizable.get("mods.error.file", e.getMessage()));
            }
            refresh();
        }

        private void removeSelected() {
            LocalMod mod = list.getSelectedValue();
            if (mod == null || !Alert.showLocQuestion("mods.remove")) {
                return;
            }
            try {
                ModManager.remove(mod);
                setMessage("mods.message.removed", mod.getName());
            } catch (Exception e) {
                log.error("Cannot remove mod {}", mod.getFile(), e);
                setError(Localizable.get("mods.error.file", e.getMessage()));
            }
            refresh();
        }

        @Override
        public void block(Object reason) {
            Blocker.blockComponents(reason, list, toggle, remove);
        }

        @Override
        public void unblock(Object reason) {
            Blocker.unblockComponents(reason, list, toggle, remove);
        }
    }

    static final class SearchPanel extends CenterPanel {
        private final ModManagerScene scene;
        private final LocalizableTextField query;
        private final ExtendedComboBox<String> gameVersion;
        private final ExtendedComboBox<ModLoader> loader;
        private final LocalizableButton searchButton, install, back;
        private final DefaultListModel<SearchHit> model = new DefaultListModel<>();
        private final JList<SearchHit> results;
        private boolean versionsLoaded;

        SearchPanel(ModManagerScene scene) {
            super(DARK_THEME, squareInsets);
            this.scene = scene;

            BorderPanel wrapper = new BorderPanel();
            wrapper.setVgap(5);

            ExtendedPanel top = new ExtendedPanel(new GridLayout(0, 1, 0, 5));

            BorderPanel queryLine = new BorderPanel(5, 0);
            query = new LocalizableTextField("mods.search.placeholder");
            query.addActionListener(e -> search());
            queryLine.setCenter(query);
            searchButton = new LocalizableButton("mods.button.search");
            searchButton.addActionListener(e -> search());
            queryLine.setEast(searchButton);
            top.add(queryLine);

            ExtendedPanel filters = new ExtendedPanel(new GridLayout(1, 2, 5, 0));
            gameVersion = new ExtendedComboBox<>(new FilterRenderer<String>() {
                @Override
                String titleOf(String value) {
                    return value;
                }
            });
            gameVersion.addItem(null);
            filters.add(gameVersion);

            loader = new ExtendedComboBox<>(new FilterRenderer<ModLoader>() {
                @Override
                String titleOf(ModLoader value) {
                    return value.title;
                }
            });
            for (ModLoader value : ModLoader.values()) {
                loader.addItem(value);
            }
            filters.add(loader);
            top.add(filters);

            BorderPanel center = new BorderPanel();
            center.setNorth(top);

            this.results = new JList<>(model);
            results.setCellRenderer(new SearchHitRenderer(results));
            results.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            results.addListSelectionListener(e -> updateButtons());

            ScrollPane scrollPane = new ScrollPane(results);
            scrollPane.setHBPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            scrollPane.setVBPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
            center.setCenter(scrollPane);
            wrapper.setCenter(center);

            ExtendedPanel buttons = new ExtendedPanel(new GridLayout(0, 2));
            install = new LocalizableButton(Images.getIcon24("download"), "mods.button.install");
            install.addActionListener(e -> installSelected());
            buttons.add(install);

            back = new LocalizableButton(Images.getIcon24("home"), "mods.button.home");
            back.addActionListener(e -> scene.getMainPane().openDefaultScene());
            buttons.add(back);

            BorderPanel bottom = new BorderPanel();
            bottom.setNorth(buttons);
            bottom.setSouth(messagePanel);
            wrapper.setSouth(bottom);
            add(wrapper);

            updateButtons();
        }

        /**
         * Called every time the scene is shown: selects filters matching the selected version.
         */
        void onShown() {
            String detected = scene.detectGameVersion();
            if (!versionsLoaded) {
                loadGameVersions();
            }
            if (detected != null) {
                ensureGameVersion(detected);
                gameVersion.setSelectedItem(detected);
            }
            loader.setSelectedItem(scene.detectLoader());
            if (model.isEmpty()) {
                search();
            }
        }

        private void ensureGameVersion(String version) {
            for (int i = 0; i < gameVersion.getItemCount(); i++) {
                if (version.equals(gameVersion.getItemAt(i))) {
                    return;
                }
            }
            gameVersion.insertItemAt(version, 1);
        }

        private void loadGameVersions() {
            Blocker.block(this, BLOCK_REASON);
            AsyncThread.execute(() -> {
                try {
                    List<String> versions = scene.client.getReleaseGameVersions();
                    SwingUtil.later(() -> {
                        for (String version : versions) {
                            gameVersion.addItem(version);
                        }
                        versionsLoaded = true;
                        Blocker.unblock(this, BLOCK_REASON);
                    });
                } catch (Exception e) {
                    log.warn("Cannot load game versions from Modrinth", e);
                    SwingUtil.later(() -> {
                        setError(Localizable.get("mods.error.network"));
                        Blocker.unblock(this, BLOCK_REASON);
                    });
                }
            });
        }

        private void search() {
            String text = query.getText().trim();
            String version = gameVersion.getSelectedValue();
            ModLoader selectedLoader = loader.getSelectedValue();
            String loaderId = selectedLoader == null ? null : selectedLoader.id;
            Blocker.block(this, BLOCK_REASON);
            AsyncThread.execute(() -> {
                try {
                    ModrinthClient.SearchResult result = scene.client.search(text, version, loaderId);
                    SwingUtil.later(() -> {
                        model.clear();
                        for (SearchHit hit : result.hits) {
                            model.addElement(hit);
                        }
                        if (model.isEmpty()) {
                            setMessage("mods.search.empty");
                        } else {
                            setMessage("mods.search.results", result.total_hits);
                        }
                        updateButtons();
                        Blocker.unblock(this, BLOCK_REASON);
                    });
                } catch (Exception e) {
                    log.warn("Modrinth search failed", e);
                    SwingUtil.later(() -> {
                        setError(Localizable.get("mods.error.network"));
                        Blocker.unblock(this, BLOCK_REASON);
                    });
                }
            });
        }

        private void installSelected() {
            SearchHit hit = results.getSelectedValue();
            File modsDir = scene.getModsDir();
            String mc = scene.detectGameVersion();
            ModLoader selectedLoader = scene.detectLoader();
            if (hit == null) {
                return;
            }
            if (modsDir == null || mc == null) {
                setError(Localizable.get("mods.error.not-installed"));
                return;
            }
            if (selectedLoader == ModLoader.ANY) {
                setError(Localizable.get("mods.error.no-loader"));
                return;
            }
            Blocker.block(this, BLOCK_REASON);
            Blocker.block(scene.installed, BLOCK_REASON);
            AsyncThread.execute(() -> {
                try {
                    List<String> names = ModManager.install(scene.client, hit.project_id, mc, selectedLoader.id, modsDir);
                    SwingUtil.later(() -> {
                        setMessage("mods.message.installed", names.isEmpty() ? hit.title : String.join(", ", names));
                        scene.installed.refresh();
                        Blocker.unblock(this, BLOCK_REASON);
                        Blocker.unblock(scene.installed, BLOCK_REASON);
                    });
                } catch (Exception e) {
                    log.warn("Cannot install mod {}", hit.project_id, e);
                    SwingUtil.later(() -> {
                        setError(Localizable.get("mods.error.install", e.getMessage()));
                        scene.installed.refresh();
                        Blocker.unblock(this, BLOCK_REASON);
                        Blocker.unblock(scene.installed, BLOCK_REASON);
                    });
                }
            });
        }

        private void updateButtons() {
            install.setEnabled(results.getSelectedValue() != null);
        }

        @Override
        public void block(Object reason) {
            Blocker.blockComponents(reason, query, searchButton, gameVersion, loader, results, install, back);
        }

        @Override
        public void unblock(Object reason) {
            Blocker.unblockComponents(reason, query, searchButton, gameVersion, loader, results, install, back);
        }
    }

    private static final class LocalModRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            LocalMod mod = (LocalMod) value;
            setText(mod.isEnabled() ? mod.getName()
                    : mod.getName() + " (" + Localizable.get("mods.disabled") + ")");
            if (!mod.isEnabled() && !isSelected) {
                setForeground(UIManager.getColor("Label.disabledForeground"));
            }
            return this;
        }
    }

    private static final class SearchHitRenderer extends JPanel implements ListCellRenderer<SearchHit> {
        private static final Color LIME = new Color(0xBFFF00);
        private static final int ICON_SIZE = 48;
        private static final ImageIcon PLACEHOLDER =
                new ImageIcon(new BufferedImage(ICON_SIZE, ICON_SIZE, BufferedImage.TYPE_INT_ARGB));
        private static final Map<String, ImageIcon> ICONS = new ConcurrentHashMap<>();
        private static final Set<String> LOADING = ConcurrentHashMap.newKeySet();

        static {
            IIORegistry.getDefaultInstance().registerServiceProvider(new WebPImageReaderSpi());
        }

        private final JList<SearchHit> list;
        private final JLabel icon = new JLabel();
        private final JLabel title = new JLabel();
        private final JLabel description = new JLabel();
        private final JLabel downloads = new JLabel();
        private final JLabel follows = new JLabel();

        SearchHitRenderer(JList<SearchHit> list) {
            super(new BorderLayout(8, 0));
            this.list = list;

            JPanel text = new JPanel();
            text.setOpaque(false);
            text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));

            JPanel counts = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            counts.setOpaque(false);
            counts.setAlignmentX(LEFT_ALIGNMENT);
            counts.add(new JLabel(Images.getIcon24("download")));
            counts.add(downloads);
            counts.add(Box.createHorizontalStrut(16));
            counts.add(new JLabel(Images.getIcon24("eye")));
            counts.add(follows);

            float size = title.getFont().getSize2D() * 1.5f;
            for (JLabel label : new JLabel[]{title, description, downloads, follows}) {
                label.setFont(label.getFont().deriveFont(size));
            }
            description.setForeground(LIME);
            downloads.setForeground(LIME);
            follows.setForeground(LIME);
            title.setAlignmentX(LEFT_ALIGNMENT);
            description.setAlignmentX(LEFT_ALIGNMENT);
            text.add(title);
            text.add(description);
            text.add(counts);

            add(icon, BorderLayout.WEST);
            add(text, BorderLayout.CENTER);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends SearchHit> list, SearchHit hit, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            setBackground(isSelected ? list.getSelectionBackground() : list.getBackground());
            title.setText(hit.title);
            title.setForeground(isSelected ? list.getSelectionForeground() : list.getForeground());
            String text = hit.description == null ? "" : hit.description;
            if (text.length() > 100) {
                text = text.substring(0, 100) + "...";
            }
            description.setText(text);
            downloads.setText(String.format(Locale.ROOT, "%,d", hit.downloads));
            follows.setText(String.format(Locale.ROOT, "%,d", hit.follows));
            icon.setIcon(loadIcon(hit.icon_url));
            return this;
        }

        private ImageIcon loadIcon(String url) {
            if (url == null || url.isEmpty()) {
                return PLACEHOLDER;
            }
            ImageIcon cached = ICONS.get(url);
            if (cached != null) {
                return cached;
            }
            if (LOADING.add(url)) {
                AsyncThread.execute(() -> {
                    try {
                        BufferedImage image = ImageIO.read(new URL(url));
                        if (image != null) {
                            ICONS.put(url, new ImageIcon(image.getScaledInstance(ICON_SIZE, ICON_SIZE, Image.SCALE_SMOOTH)));
                        }
                    } catch (Exception e) {
                        log.debug("Cannot load mod icon: " + url, e);
                    }
                    SwingUtil.later(() -> list.repaint());
                });
            }
            return PLACEHOLDER;
        }
    }

    // Dark theme for mod manager panels (black background)
    private static final CenterPanelTheme DARK_THEME = new CenterPanelTheme() {
        @Override
        public Color getBackground() {
            return new Color(0, 0, 0, 255); // Black
        }

        @Override
        public Color getPanelBackground() {
            return new Color(0, 0, 0, 255); // Black
        }

        @Override
        public Color getFocus() {
            return Color.WHITE;
        }

        @Override
        public Color getFocusLost() {
            return new Color(180, 180, 180);
        }

        @Override
        public Color getSuccess() {
            return new Color(78, 196, 78);
        }

        @Override
        public Color getFailure() {
            return new Color(179, 0, 0);
        }

        @Override
        public Color getBorder() {
            return new Color(80, 80, 80);
        }

        @Override
        public Color getShadow() {
            return new Color(0, 0, 0, 180);
        }

        @Override
        public int getArc() {
            return 16;
        }
    };

    private abstract static class FilterRenderer<T> extends DefaultListCellRenderer {
        abstract String titleOf(T value);

        @Override
        @SuppressWarnings("unchecked")
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            T typed = (T) value;
            setText(value == null || isAnyLoader(value) ? Localizable.get("mods.filter.any") : titleOf(typed));
            return this;
        }

        private static boolean isAnyLoader(Object value) {
            return value instanceof ModLoader && ((ModLoader) value).id == null;
        }
    }
}
