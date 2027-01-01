// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.volcano.VolcanoActivity;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefPreview;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.biome.Biome;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * "Pick on the map" (round 416): the relief world the creation screen is set to, drawn before it is made
 * ({@link StartMap}, {@link ReliefPreview}), to point at the place to start. Dragged with the mouse and zoomed with its
 * wheel; the named places, the large volcanoes and the plates' borders are named under the mouse. A click takes the dry,
 * level ground nearest it that no large volcano reaches, and says where that is and in what biome; the button under the
 * map hands it to {@link ClimateButtons}. Nothing of the map is kept once the screen is left.
 */
final class StartMapScreen extends Screen {

    private static final int MARGIN = 10, TOP = 22, FOOT = 56;
    /** Blocks from the middle to the map's nearer pair of sides as it opens, and at its closest and widest. */
    private static final double REACH = 16000, REACH_LEAST = 700, REACH_MOST = 64000;
    /** How far from the middle of the world the map may be moved, blocks. */
    private static final double FAR = 2_000_000;
    private static final int MARK = 4;

    private final Screen parent;
    private final ReliefPreview.Setup setup;
    private final Consumer<ReliefPreview.Spot> done;

    private ReliefPreview preview;
    private StartMap map;
    private double cx, cz, reach = REACH;
    private boolean changed;
    private int sinceLook;
    private Button take;

    /** The place taken so far, how far it was moved from the click, and the click being worked on (null: none). */
    private volatile ReliefPreview.Spot spot;
    private volatile int moved;
    private volatile int[] asked;
    private volatile boolean nothing;

    private volatile StartMap.Point under;
    private int underX = Integer.MIN_VALUE, underZ;
    private volatile boolean asking;

    private boolean dragging;
    private double dragged;
    /** Whether the map could not even be begun, and whether a failed map's pictures have been let go. */
    private boolean broken, emptied;

    /** @param setup what the map is of; null where the creation screen's settings could not be read, which the screen then says */
    StartMapScreen(Screen parent, ReliefPreview.Setup setup, ReliefPreview.Spot before, Consumer<ReliefPreview.Spot> done) {
        super(Component.translatable("fts_geology.start_map.title"));
        this.parent = parent;
        this.setup = setup;
        this.done = done;
        this.spot = before;
        if (before != null) {
            cx = before.x();
            cz = before.z();
        }
    }

    @Override
    protected void init() {
        if (setup != null && (preview == null || preview.closed()) && state() != ReliefPreview.State.FAILED) {
            try {
                preview = ReliefPreview.open(setup);
                map = new StartMap(preview);
            } catch (RuntimeException | Error e) {
                // No memory left for its threads, say. The world is made without a map as well as with one.
                com.jeladastudios.ftsgeology.GeysersMod.LOGGER.error("Start map: could not be begun", e);
                if (preview != null) preview.close();
                preview = null;
                broken = true;
            }
        }
        int w = Math.min(150, (width - 2 * MARGIN - 8) / 2), y = height - 26;
        take = addRenderableWidget(Button.builder(Component.translatable("fts_geology.start_map.take"), b -> {
            ReliefPreview.Spot s = spot;
            if (s == null) return;
            done.accept(s);
            leave();
        }).bounds(width / 2 - w - 4, y, w, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(width / 2 + 4, y, w, 20).build());
        addRenderableWidget(Button.builder(Component.literal("+"), b -> zoom(0.5, mapMidX(), mapMidY()))
                .bounds(right() - 18, TOP + 4, 14, 14).build());
        addRenderableWidget(Button.builder(Component.literal("-"), b -> zoom(2, mapMidX(), mapMidY()))
                .bounds(right() - 18, TOP + 20, 14, 14).build());
        changed = true;
        sinceLook = 100;
    }

    private ReliefPreview.State state() {
        if (setup == null || broken) return ReliefPreview.State.FAILED;
        return preview == null ? ReliefPreview.State.OPENING : preview.state();
    }

    private void leave() {
        minecraft.setScreen(parent);
    }

    @Override
    public void onClose() {
        done.accept(null);
        leave();
    }

    @Override
    public void removed() {
        if (preview != null) preview.close();
        if (map != null) map.close();
    }

    // === Where the map lies ================================================

    private int right() {
        return width - MARGIN;
    }

    private int bottom() {
        return height - FOOT;
    }

    private double mapMidX() {
        return width / 2.0;
    }

    private double mapMidY() {
        return (TOP + bottom()) / 2.0;
    }

    /** Blocks one of the screen's units covers. */
    private double scale() {
        return 2 * reach / Math.max(right() - MARGIN, bottom() - TOP);
    }

    private double worldX(double sx) {
        return cx + (sx - mapMidX()) * scale();
    }

    private double worldZ(double sy) {
        return cz + (sy - mapMidY()) * scale();
    }

    private double screenX(double x) {
        return mapMidX() + (x - cx) / scale();
    }

    private double screenY(double z) {
        return mapMidY() + (z - cz) / scale();
    }

    private boolean onMap(double x, double y) {
        return x >= MARGIN && x < right() && y >= TOP && y < bottom();
    }

    private void zoom(double by, double sx, double sy) {
        double x = worldX(sx), z = worldZ(sy);
        reach = Math.max(REACH_LEAST, Math.min(REACH_MOST, reach * by));
        cx = x - (sx - mapMidX()) * scale();
        cz = z - (sy - mapMidY()) * scale();
        move();
    }

    private void move() {
        cx = Math.max(-FAR, Math.min(FAR, cx));
        cz = Math.max(-FAR, Math.min(FAR, cz));
        changed = true;
    }

    // === The mouse =========================================================

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        if (button != 0 || !onMap(x, y)) return false;
        dragging = true;
        dragged = 0;
        return true;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (!dragging) return super.mouseDragged(x, y, button, dx, dy);
        dragged += Math.abs(dx) + Math.abs(dy);
        if (dragged > 3) {
            cx -= dx * scale();
            cz -= dy * scale();
            move();
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (dragging && button == 0) {
            dragging = false;
            if (dragged <= 3 && onMap(x, y) && state() == ReliefPreview.State.READY) click(x, y);
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double amount) {
        if (!onMap(x, y) || amount == 0) return super.mouseScrolled(x, y, amount);
        zoom(Math.pow(2, -0.5 * Math.signum(amount)), x, y);
        return true;
    }

    private void click(double x, double y) {
        // A named place past the map's edge stands on the edge: a click there goes to it.
        for (Mark m : marks()) {
            if (!m.past() || Math.abs(m.sx() - x) > MARK + 2 || Math.abs(m.sy() - y) > MARK + 2) continue;
            cx = m.x();
            cz = m.z();
            move();
            return;
        }
        asked = new int[] {(int) Math.floor(worldX(x)), (int) Math.floor(worldZ(y))};
        spot = null;
        nothing = false;
        seek();
    }

    /** Orders the search for the ground nearest the click: again where a moved view took the order back. */
    private void seek() {
        int[] at = asked;
        if (at == null || map.seeking()) return;
        map.fit(at[0], at[1], s -> {
            if (asked != at) return;
            if (s != null) moved = (int) Math.round(Math.hypot(s.x() - at[0], s.z() - at[1]));
            spot = s;
            nothing = s == null;
            asked = null;
        });
    }

    // === Each tick and frame ===============================================

    @Override
    public void tick() {
        sinceLook++;
        ReliefPreview.State state = state();
        if (state == ReliefPreview.State.FAILED && map != null && !emptied) {
            emptied = true;
            asked = null;
            map.close();
        }
        if (state != ReliefPreview.State.READY && state != ReliefPreview.State.SKETCH) return;
        // While the mouse drags, four times a second; at rest twice, to order what a finished pass leaves open.
        if (sinceLook < (changed ? 4 : 10)) return;
        if (!changed && map.left() == 0 && asked == null) return;
        sinceLook = 0;
        changed = false;
        double s = scale();
        map.look(cx, cz, (right() - MARGIN) / 2.0 * s, (bottom() - TOP) / 2.0 * s, s / minecraft.getWindow().getGuiScale());
        if (state == ReliefPreview.State.READY) seek();
        // A question about the ground under the mouse may have been taken back with the rest: asked again.
        if (asking) {
            asking = false;
            underX = Integer.MIN_VALUE;
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderDirtBackground(g);
        g.drawCenteredString(font, setup == null ? title
                : title.copy().append(Component.literal("  " + setup.seed()).withStyle(ChatFormatting.GRAY)), width / 2, 8, 0xFFFFFF);
        g.fill(MARGIN - 1, TOP - 1, right() + 1, bottom() + 1, 0xFF000000);
        g.fill(MARGIN, TOP, right(), bottom(), 0xFF26303A);
        ReliefPreview.State state = state();
        if (state == ReliefPreview.State.READY || state == ReliefPreview.State.SKETCH) {
            g.enableScissor(MARGIN, TOP, right(), bottom());
            RenderSystem.setShaderColor(1, 1, 1, 1);
            Matrix4f pose = g.pose().last().pose();
            g.flush();
            map.draw((texture, x, z, side) -> quad(pose, texture, (float) screenX(x), (float) screenY(z), (float) screenX(x + side), (float) screenY(z + side)));
            List<Component> named = drawMarks(g, mouseX, mouseY);
            ReliefPreview.Spot s = spot;
            int[] at = asked;
            if (s != null) pin(g, screenX(s.x()), screenY(s.z()), 0xFF35D04A);
            else if (at != null) pin(g, screenX(at[0]), screenY(at[1]), 0xFFFFFFFF);
            drawScale(g);
            g.disableScissor();
            foot(g, mouseX, mouseY);
            take.active = s != null;
            super.render(g, mouseX, mouseY, partial);
            if (!named.isEmpty() && onMap(mouseX, mouseY)) g.renderComponentTooltip(font, named, mouseX, mouseY);
        } else {
            boolean failed = state == ReliefPreview.State.FAILED, memory = failed && preview != null && preview.outOfMemory();
            line(g, Component.translatable(memory ? "fts_geology.start_map.failed.memory" : failed ? "fts_geology.start_map.failed"
                    : "fts_geology.start_map.opening"), (int) mapMidY() - 4, 0xFFFFFF);
            if (failed) line(g, Component.translatable("fts_geology.start_map.failed.world"), (int) mapMidY() + 8, 0xA8A8A8);
            take.active = false;
            super.render(g, mouseX, mouseY, partial);
        }
    }

    private static void quad(Matrix4f pose, int texture, float x0, float y0, float x1, float y1) {
        RenderSystem.setShaderTexture(0, texture);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        b.vertex(pose, x0, y0, 0).uv(0, 0).endVertex();
        b.vertex(pose, x0, y1, 0).uv(0, 1).endVertex();
        b.vertex(pose, x1, y1, 0).uv(1, 1).endVertex();
        b.vertex(pose, x1, y0, 0).uv(1, 0).endVertex();
        BufferUploader.drawWithShader(b.end());
    }

    /** The two lines under the map: the place taken, and what the mouse is over. */
    private void foot(GuiGraphics g, int mouseX, int mouseY) {
        ReliefPreview.Spot s = spot;
        Component first;
        if (asked != null) first = Component.translatable("fts_geology.start_map.looking");
        else if (nothing) first = Component.translatable("fts_geology.start_map.nothing").withStyle(ChatFormatting.GOLD);
        else if (s != null) {
            MutableComponent c = Component.translatable("fts_geology.start_map.picked", s.x(), s.y(), s.z(), biome(s.biome()));
            if (moved > 24) c.append(Component.literal(" ")).append(Component.translatable("fts_geology.start_map.moved", moved).withStyle(ChatFormatting.GRAY));
            first = c;
        } else first = Component.translatable("fts_geology.start_map.hint");
        line(g, first, bottom() + 5, 0xFFFFFF);
        if (preview.state() != ReliefPreview.State.READY) {
            line(g, Component.translatable("fts_geology.start_map.opening"), bottom() + 16, 0xA8A8A8);
        } else if (onMap(mouseX, mouseY)) {
            int x = (int) Math.floor(worldX(mouseX)), z = (int) Math.floor(worldZ(mouseY));
            if (!asking && (x != underX || z != underZ)) {
                underX = x;
                underZ = z;
                asking = true;
                map.ask(x, z, 5 * scale(), p -> {
                    under = p;
                    asking = false;
                });
            }
            StartMap.Point p = under;
            if (p != null) {
                MutableComponent c = p.sea() ? Component.translatable("fts_geology.start_map.sea", p.x(), p.z(), 63 - p.y())
                        : Component.translatable("fts_geology.start_map.land", p.x(), p.z(), p.y(), biome(p.biome()));
                line(g, c, bottom() + 16, 0xA8A8A8);
            }
        } else if (map.left() > 0) {
            line(g, Component.translatable("fts_geology.start_map.drawing"), bottom() + 16, 0xA8A8A8);
        }
    }

    /** A line under the map, made narrower where it would run past the screen. */
    private void line(GuiGraphics g, Component text, int y, int colour) {
        int w = font.width(text), room = width - 8;
        if (w <= room) {
            g.drawCenteredString(font, text, width / 2, y, colour);
            return;
        }
        float by = (float) room / w;
        g.pose().pushPose();
        g.pose().translate(width / 2.0, y + 4 * (1 - by), 0);
        g.pose().scale(by, by, 1);
        g.drawCenteredString(font, text, 0, 0, colour);
        g.pose().popPose();
    }

    private static Component biome(Holder<Biome> b) {
        return b.unwrapKey().<Component>map(k -> Component.translatable("biome." + k.location().getNamespace() + "." + k.location().getPath()))
                .orElse(Component.literal("?"));
    }

    // === The marks =========================================================

    /** A mark: where it stands on the screen and in the world, whether the place itself lies past the map's edge. */
    private record Mark(double sx, double sy, int x, int z, boolean past, Component name, int colour, boolean place) {}

    private List<Mark> marks() {
        List<Mark> out = new ArrayList<>();
        if (state() != ReliefPreview.State.READY) return out;
        for (StartMap.Volcano v : map.volcanoes()) {
            double x = screenX(v.site().x()), y = screenY(v.site().z());
            if (!onMap(x, y)) continue;
            Component kind = Component.translatable("volcano.fts_geology.kind." + v.kind());
            if (v.alive() && v.activity() != VolcanoActivity.ACTIVE) {
                kind = Component.translatable("volcano.fts_geology.activity." + v.activity().name().toLowerCase(Locale.ROOT), kind);
            }
            int colour = !v.alive() || v.activity() == VolcanoActivity.EXTINCT ? 0xFFB8B8B8 : v.activity() == VolcanoActivity.DORMANT ? 0xFFF0A030 : 0xFFF04030;
            out.add(new Mark(x, y, v.site().x(), v.site().z(), false, capital(kind), colour, false));
        }
        for (ReliefPreview.Place p : preview.places()) {
            double x = screenX(p.x()), y = screenY(p.z()), in = MARK + 2;
            boolean past = !onMap(x, y);
            double ex = Math.max(MARGIN + in, Math.min(right() - in, x)), ey = Math.max(TOP + in, Math.min(bottom() - in, y));
            Component name = Component.translatable("fts_geology.start_map.place." + p.name());
            out.add(new Mark(ex, ey, p.x(), p.z(), past, name, p.name().equals("yellowstone") ? 0xFFF7D23A : 0xFFFFFFFF, true));
        }
        return out;
    }

    /** The kinds' names are written for the middle of a sentence. */
    private static Component capital(Component c) {
        String s = c.getString();
        if (s.isEmpty()) return c;
        Locale l = net.minecraft.client.Minecraft.getInstance().getLanguageManager().getJavaLocale();
        return Component.literal(s.substring(0, 1).toUpperCase(l) + s.substring(1));
    }

    private List<Component> drawMarks(GuiGraphics g, int mouseX, int mouseY) {
        List<Component> named = new ArrayList<>();
        for (Mark m : marks()) {
            int x = (int) Math.round(m.sx()), y = (int) Math.round(m.sy());
            triangle(g, x, y, m.colour(), m.past());
            if (Math.abs(mouseX - x) > MARK + 1 || Math.abs(mouseY - y) > MARK + 1) continue;
            named.add(m.name());
            if (m.past()) {
                double km = Math.hypot(m.x() - cx, m.z() - cz) / 1000;
                named.add(Component.translatable("fts_geology.start_map.away", String.format(Locale.ROOT, "%.0f", km)).withStyle(ChatFormatting.GRAY));
            } else {
                named.add(Component.literal(m.x() + ", " + m.z()).withStyle(ChatFormatting.GRAY));
            }
        }
        StartMap.Point p = under;
        if (named.isEmpty() && p != null && p.border() != null && p.border() != FaultType.INTERIOR
                && Math.abs(screenX(p.x()) - mouseX) < 6 && Math.abs(screenY(p.z()) - mouseY) < 6) {
            named.add(Component.translatable("fts_geology.start_map.border"));
            named.add(Component.translatable("fault.fts_geology." + p.border().name().toLowerCase(Locale.ROOT)).withStyle(ChatFormatting.GRAY));
        }
        return named;
    }

    /** A peak: a small triangle with a dark edge; for a place past the edge half as bright. */
    private static void triangle(GuiGraphics g, int x, int y, int colour, boolean past) {
        int c = past ? 0xFF000000 | StartMapColours.shade(colour & 0xFFFFFF, 0.6) : colour;
        for (int r = -1; r <= MARK + 1; r++) {
            int half = Math.max(0, r) + (r < 0 ? 0 : 1);
            g.fill(x - half, y - MARK / 2 + r - 1, x + half + 1, y - MARK / 2 + r, 0xFF101010);
        }
        for (int r = 0; r <= MARK; r++) g.fill(x - r, y - MARK / 2 + r - 1, x + r + 1, y - MARK / 2 + r, r == MARK ? 0xFF101010 : c);
    }

    /** The start place: a ring with a cross in it. */
    private static void pin(GuiGraphics g, double sx, double sy, int colour) {
        int x = (int) Math.round(sx), y = (int) Math.round(sy);
        g.fill(x - 7, y - 1, x + 8, y + 2, 0xFF101010);
        g.fill(x - 1, y - 7, x + 2, y + 8, 0xFF101010);
        g.fill(x - 6, y, x + 7, y + 1, colour);
        g.fill(x, y - 6, x + 1, y + 7, colour);
    }

    /** How wide a round number of blocks lies on the map, at its lower left. */
    private void drawScale(GuiGraphics g) {
        double s = scale();
        int blocks = 100;
        for (int step : new int[] {200, 500, 1000, 2000, 5000, 10000, 20000}) if (step / s <= 90) blocks = step;
        int w = (int) Math.round(blocks / s), x = MARGIN + 6, y = bottom() - 6;
        Component text = blocks >= 1000 ? Component.translatable("fts_geology.start_map.km", blocks / 1000)
                : Component.translatable("fts_geology.start_map.blocks", blocks);
        g.fill(x - 3, y - 14, x + Math.max(w, font.width(text)) + 4, y + 4, 0x90000000);
        g.fill(x, y, x + w, y + 1, 0xFFFFFFFF);
        g.fill(x, y - 2, x + 1, y + 1, 0xFFFFFFFF);
        g.fill(x + w - 1, y - 2, x + w, y + 1, 0xFFFFFFFF);
        g.drawString(font, text, x, y - 12, 0xFFFFFF, false);
    }
}
