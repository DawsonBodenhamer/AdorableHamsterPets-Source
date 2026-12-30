package net.dawson.adorablehamsterpets.client.sound;

import net.dawson.adorablehamsterpets.AdorableHamsterPets;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.ElementListWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.SoundManager;
import net.minecraft.client.sound.WeightedSoundSet;
import net.minecraft.screen.ScreenTexts;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Edits a private copy of the player's sound settings until the player selects Done.
 */
public final class HamsterSoundScreen extends Screen {
    private static final Pattern NUMBER = Pattern.compile("^(.*?)([0-9]+)$");

    public static void open() {
        MinecraftClient client = MinecraftClient.getInstance();
        client.setScreen(new HamsterSoundScreen(client.currentScreen));
    }

    private static MutableText label(String key, Object... args) {
        return Text.translatable("gui.adorablehamsterpets.sounds." + key, args);
    }

    private static Text toggle(Text text, boolean open) {
        return Text.literal(open ? "▼ " : "▶ ").append(text);
    }

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Screen State
     * ────────────────────────────────────────────────────────────────────────────*/

    private final Screen parent;
    private final SoundLevels draft = HamsterMixer.draft();
    private final Set<String> open = new HashSet<>();

    private boolean expanded;
    private String query = "";
    private SoundList list;

    private Preview preview;
    private long stopAt;
    private int generation;
    private boolean saveError;

    private HamsterSoundScreen(Screen parent) {
        super(label("title"));
        this.parent = parent;
    }

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Screen Lifecycle
     * ────────────────────────────────────────────────────────────────────────────*/

    @Override
    protected void init() {
        generation = HamsterMixer.generation();
        int size = Math.min(width - 28, 460);
        int left = (width - size) / 2;

        // --- Pinned Controls ---
        LevelSlider overall = addDrawableChild(new LevelSlider(label("overall"), draft.overall(), value -> {
            draft.overall(value);
            stopPreview();
            if (list != null) list.refreshButtons();
        }));
        int labelWidth = Math.max(100, textRenderer.getWidth(label("overall")) + 8);
        overall.setWidth(size - labelWidth - 58);
        overall.setX(left + labelWidth);
        overall.setY(25);
        addDrawableChild(ButtonWidget.builder(label("reset"), button -> {
            if (hasShiftDown()) resetAll();
        }).dimensions(left + size - 54, 25, 54, 20)
                .tooltip(Tooltip.of(label("reset_all_hint")))
                .narrationSupplier(text -> label("reset_all_hint")).build());
        addDrawableChild(ButtonWidget.builder(toggle(label("individual"), expanded), b -> {
            expanded = !expanded;
            stopPreview();
            clearAndInit();
        }).dimensions(left, 49, size, 20).build());

        // --- Individual Sounds ---
        list = null;
        if (expanded) {
            TextFieldWidget search = addDrawableChild(new TextFieldWidget(textRenderer, left + 1, 74,
                    size - 2, 18, label("search")));
            search.setPlaceholder(label("search"));
            search.setText(query);
            list = addDrawableChild(new SoundList(client, size));
            search.setChangedListener(value -> {
                query = value;
                list.populate(false);
            });
        }

        // --- Footer ---
        addDrawableChild(ButtonWidget.builder(ScreenTexts.CANCEL, b -> close())
                .dimensions(width / 2 - 126, height - 26, 122, 20).build());
        addDrawableChild(ButtonWidget.builder(ScreenTexts.DONE, b -> save())
                .dimensions(width / 2 + 4, height - 26, 122, 20).build());
    }

    @Override
    public void close() {
        stopPreview();
        client.setScreen(parent);
    }

    @Override
    public void removed() {
        stopPreview();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context);
        super.render(context, mouseX, mouseY, delta);
        context.drawTextWithShadow(textRenderer, label("overall"), (width - Math.min(width - 28, 460)) / 2, 31, 0xffffff);
        context.drawCenteredTextWithShadow(textRenderer, saveError ? label("error") : title,
                width / 2, 9, saveError ? 0xff8888 : 0xffffff);
    }

    @Override
    public void tick() {
        if (preview != null && Util.getMeasuringTimeMs() >= stopAt) stopPreview();
        if (generation != HamsterMixer.generation()) {
            stopPreview();
            clearAndInit();
        }
    }

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Settings and Preview Actions
     * ────────────────────────────────────────────────────────────────────────────*/

    private void resetAll() {
        stopPreview();
        draft.resetAll();
        double scroll = list == null ? 0 : list.getScrollAmount();
        clearAndInit();
        if (list != null) list.setScrollAmount(scroll);
    }

    private void save() {
        stopPreview();
        try {
            HamsterMixer.apply(draft);
            close();
        } catch (IOException failure) {
            AdorableHamsterPets.LOGGER.error("Could not save hamster sounds", failure);
            saveError = true;
        }
    }

    private void stopPreview() {
        if (preview != null) client.getSoundManager().stop(preview);
        preview = null;
    }

    private void play(Identifier id) {
        stopPreview();
        preview = new Preview(id, draft.gain(id, true));
        stopAt = Util.getMeasuringTimeMs() + 3000;
        client.getSoundManager().play(preview);
    }

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Sound Controls
     * ────────────────────────────────────────────────────────────────────────────*/

    private static SoundCategory previewCategory(Identifier id) {
        String path = id.getPath();
        return path.startsWith("hamster_shoulder_") || path.startsWith("hamster_mount") || path.equals("hamster_dismount")
                ? SoundCategory.PLAYERS : SoundCategory.NEUTRAL;
    }

    private static final class Preview extends PositionedSoundInstance implements HamsterMixer.Preview {
        Preview(Identifier id, float gain) {
            super(id, previewCategory(id), gain, 1, SoundInstance.createRandom(), false, 0,
                    AttenuationType.NONE, 0, 0, 0, true);
        }
    }

    private static final class LevelSlider extends SliderWidget {
        private final Text name;
        private final IntConsumer change;

        LevelSlider(Text name, int level, IntConsumer change) {
            super(0, 0, 100, 20, Text.empty(), level / 100d);
            this.name = name;
            this.change = change;
            updateMessage();
        }

        void reset() {
            value = 1;
            applyValue();
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Text.literal(Math.round(value * 100) + "%"));
        }

        @Override
        protected MutableText getNarrationMessage() {
            return name.copy().append(" ").append(getMessage());
        }

        @Override
        protected void applyValue() {
            change.accept((int) Math.round(value * 100));
        }
    }

    private record Clip(Identifier id, String family, String number, String name) {
        static Clip from(Identifier id) {
            String path = id.getPath().replaceFirst("^hamster_", "");
            Matcher match = NUMBER.matcher(path);
            String number = match.matches() ? match.group(2) : "";
            String stem = path.substring(0, path.length() - number.length());
            String family = stem.replace('_', ' ').replace('.', ' ').replace('/', ' ').trim();
            family = family.isEmpty() ? path : family.substring(0, 1).toUpperCase(Locale.ROOT) + family.substring(1);
            WeightedSoundSet set = MinecraftClient.getInstance().getSoundManager().get(id);
            String subtitle = set != null && set.getSubtitle() != null ? set.getSubtitle().getString() : "";
            String name = subtitle.isBlank() || subtitle.startsWith("subtitles.") ? family : subtitle;
            if (!number.isEmpty()) name += " " + number;
            return new Clip(id, family, number, name);
        }
    }

    private final class SoundList extends ElementListWidget<Row> {
        private final int size;
        private final TreeMap<String, List<Clip>> groups = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        SoundList(MinecraftClient client, int size) {
            super(client, HamsterSoundScreen.this.width, HamsterSoundScreen.this.height, 96, HamsterSoundScreen.this.height - 32, 24);
            setRenderBackground(false);
            setRenderHorizontalShadows(false);
            this.size = size;
            for (Identifier id : HamsterMixer.catalog()) {
                Clip clip = Clip.from(id);
                groups.computeIfAbsent(clip.family(), key -> new ArrayList<>()).add(clip);
            }
            groups.values().forEach(group -> group.sort(Comparator.comparingInt((Clip clip) -> clip.number.length())
                    .thenComparing(Clip::number).thenComparing(Clip::name).thenComparing(Clip::id)));
            populate(false);
        }

        @Override
        public int getRowWidth() {
            return size;
        }

        @Override
        protected int getScrollbarPositionX() {
            return (width + size) / 2 + 3;
        }

        void populate(boolean keepPosition) {
            double scroll = getScrollAmount();
            setFocused(null);
            setSelected(null);
            clearEntries();
            String filter = query.strip().toLowerCase(Locale.ROOT);
            groups.forEach((family, group) -> {
                List<Clip> matches = group.stream().filter(clip ->
                        (family + " " + clip.name + " " + clip.id).toLowerCase(Locale.ROOT).contains(filter)).toList();
                if (matches.isEmpty()) return;
                boolean show = !filter.isEmpty() || open.contains(family);
                ButtonWidget header = ButtonWidget.builder(toggle(Text.literal(family), show), button -> {
                    if (!open.remove(family)) open.add(family);
                    populate(true);
                }).size(size, 20).build();
                header.active = filter.isEmpty();
                addEntry(new Row(header));
                if (show) matches.forEach(clip -> addEntry(new Row(clip, size)));
            });
            setScrollAmount(keepPosition ? scroll : 0);
        }

        void refreshButtons() {
            children().forEach(Row::refresh);
        }
    }

    private final class Row extends ElementListWidget.Entry<Row> {
        private final List<ClickableWidget> widgets;
        private final Clip clip;
        private ButtonWidget play;

        Row(ButtonWidget header) {
            clip = null;
            widgets = List.of(header);
        }

        Row(Clip clip, int size) {
            this.clip = clip;
            Text name = Text.literal(clip.name);
            LevelSlider slider = new LevelSlider(name, draft.level(clip.id), value -> {
                draft.set(clip.id, value);
                stopPreview();
                refresh();
            });
            slider.setWidth(Math.min(148, size / 4));
            slider.setTooltip(Tooltip.of(name.copy().append("\n" + clip.id)));
            play = new ButtonWidget(0, 0, 44, 20, label("play"), button -> play(clip.id),
                    text -> label("play").append(" ").append(name)) {
                @Override
                public void playDownSound(SoundManager soundManager) {
                    // Only the recording should be audible during a preview
                }
            };
            ButtonWidget reset = ButtonWidget.builder(label("reset"), b -> slider.reset()).size(50, 20)
                    .narrationSupplier(s -> label("reset").append(" ").append(name)).build();
            widgets = List.of(slider, play, reset);
            refresh();
        }

        void refresh() {
            if (play == null) return;
            String reason = null;
            if (draft.overall() == 0) reason = "overall_off";
            else if (client.options.getSoundVolume(SoundCategory.MASTER) == 0
                    || client.options.getSoundVolume(previewCategory(clip.id)) == 0) reason = "channel_off";
            else if (!HamsterMixer.available(clip.id)) reason = "missing";
            play.active = reason == null;
            play.setTooltip(Tooltip.of(reason != null ? label(reason) :
                    draft.level(clip.id) == 0 ? label("muted") : Text.literal(clip.name)));
        }

        @Override
        public List<ClickableWidget> children() {
            return widgets;
        }

        @Override
        public List<ClickableWidget> selectableChildren() {
            return widgets;
        }

        @Override
        public void render(DrawContext context, int index, int y, int x, int width, int height,
                           int mouseX, int mouseY, boolean hovered, float delta) {
            int right = x + width;
            for (int i = widgets.size() - 1; i >= 0; i--) {
                ClickableWidget widget = widgets.get(i);
                right -= widget.getWidth();
                widget.setX(right);
                widget.setY(y);
                widget.render(context, mouseX, mouseY, delta);
                right -= 4;
            }
            if (clip != null) {
                int room = right - x;
                String title = clip.name;
                if (textRenderer.getWidth(title) > room) {
                    String suffix = "… " + clip.number;
                    title = textRenderer.trimToWidth(title, room - textRenderer.getWidth(suffix)) + suffix;
                }
                context.drawTextWithShadow(textRenderer, title, x, y + 6, 0xffffff);
            }
        }
    }
}
