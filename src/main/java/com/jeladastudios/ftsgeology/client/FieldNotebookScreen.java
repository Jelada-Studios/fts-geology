package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.instrument.RockTypes;
import com.jeladastudios.ftsgeology.network.TerminalPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.List;

/**
 * A field notebook's pages, drawn in code: four tabs -- the rocks and the minerals the hammer has named, the finds, the
 * quakes felt -- each a list of what was written down, where and on which day, newest finds and quakes first. The
 * mouse wheel turns the list.
 */
public class FieldNotebookScreen extends Screen {

    private static final int W = 300, H = 220, ROW = 10;
    private static final int BG = 0xF0201A14, HEADER = 0xFF4A3622, BORDER = 0xFF7A5A36, TEXT = 0xFFF2E8D8, DIM = 0xFFB59E80,
            TAB = 0xFF33281C, TAB_ON = 0xFF6B4E2E;
    private static final String[] TABS = {"rocks", "minerals", "finds", "quakes"};

    private final CompoundTag data;
    private int tab;
    private int scroll;

    private FieldNotebookScreen(CompoundTag data) {
        super(Component.translatable("item.fts_geology.field_notebook"));
        this.data = data;
    }

    public static void receive(TerminalPacket p) {
        if (p.open()) Minecraft.getInstance().setScreen(new FieldNotebookScreen(p.data()));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** The rows of the open tab, already broken to the page's width. */
    private List<FormattedCharSequence> rows() {
        List<FormattedCharSequence> out = new ArrayList<>();
        int w = W - 16;
        switch (tab) {
            case 0, 1 -> {
                CompoundTag kinds = data.getCompound(tab == 0 ? "Rocks" : "Minerals");
                for (String id : kinds.getAllKeys()) {
                    Block b = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
                    CompoundTag at = kinds.getCompound(id);
                    Component line = Component.translatable("notebook.fts_geology.kind", b.getName(),
                            Component.translatable(RockTypes.display(b.defaultBlockState()).nameKey()), where(at));
                    out.addAll(font.split(line, w));
                }
            }
            case 2 -> {
                ListTag finds = data.getList("Finds", Tag.TAG_COMPOUND);
                for (int i = finds.size() - 1; i >= 0; i--) {
                    CompoundTag f = finds.getCompound(i);
                    Component text = Component.Serializer.fromJson(f.getString("Text"), net.minecraft.core.RegistryAccess.EMPTY);
                    out.addAll(font.split(where(f).copy().withStyle(net.minecraft.ChatFormatting.GRAY), w));
                    if (text != null) out.addAll(font.split(text, w));
                    out.add(FormattedCharSequence.EMPTY);
                }
            }
            default -> {
                ListTag quakes = data.getList("Quakes", Tag.TAG_COMPOUND);
                for (int i = quakes.size() - 1; i >= 0; i--) {
                    CompoundTag q = quakes.getCompound(i);
                    int mmi = q.getInt("Mmi");
                    Component felt = Component.translatable("message.fts_geology.mercalli." + mmi);
                    Component line = q.contains("M")
                            ? Component.translatable("notebook.fts_geology.quake.read", String.format(java.util.Locale.ROOT, "%.1f",
                                    q.getDouble("M")), q.getInt("Away"),
                                    Component.translatable("prospect.fts_geology.dir." + q.getString("Dir")), felt, where(q))
                            : Component.translatable("notebook.fts_geology.quake.felt", felt, where(q));
                    out.addAll(font.split(line, w));
                }
            }
        }
        if (out.isEmpty()) out.addAll(font.split(Component.translatable("notebook.fts_geology.empty." + TABS[tab]), w));
        return out;
    }

    private static Component where(CompoundTag at) {
        return Component.translatable("notebook.fts_geology.where", at.getInt("X"), at.getInt("Y"), at.getInt("Z"),
                at.getLong("Day"));
    }

    /**
     * The page is drawn with the background. In 1.21 {@link #render} draws the background, blurred, itself: a page
     * drawn before it was blurred along with the world.
     */
    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        super.renderBackground(g, mx, my, partial);
        int left = (width - W) / 2, top = (height - H) / 2;
        g.fill(left, top, left + W, top + H, BG);
        g.fill(left, top, left + W, top + 1, BORDER);
        g.fill(left, top + H - 1, left + W, top + H, BORDER);
        g.fill(left, top, left + 1, top + H, BORDER);
        g.fill(left + W - 1, top, left + W, top + H, BORDER);
        g.fill(left + 1, top + 1, left + W - 1, top + 17, HEADER);
        g.drawString(font, title, left + 8, top + 5, TEXT, false);
        // The tabs, each as wide as a quarter of the page.
        int tw = (W - 2) / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            int x0 = left + 1 + i * tw;
            g.fill(x0, top + 18, x0 + tw - 1, top + 31, i == tab ? TAB_ON : TAB);
            Component name = Component.translatable("notebook.fts_geology.tab." + TABS[i], count(i));
            int nw = font.width(name);
            if (nw <= tw - 4) {
                g.drawString(font, name, x0 + (tw - nw) / 2, top + 21, i == tab ? TEXT : DIM, false);
            } else {
                // A long name with a large count (Turkish, a hundred minerals) is drawn a little smaller so that it
                // stays inside its own tab instead of running into the next one's.
                float f = (tw - 4) / (float) nw;
                g.pose().pushPose();
                g.pose().translate(x0 + 2, top + 21 + 4 * (1 - f), 0);
                g.pose().scale(f, f, 1);
                g.drawString(font, name, 0, 0, i == tab ? TEXT : DIM, false);
                g.pose().popPose();
            }
        }
        List<FormattedCharSequence> rows = rows();
        int fits = (H - 40) / ROW;
        scroll = Math.max(0, Math.min(scroll, rows.size() - fits));
        int y = top + 36;
        for (int i = scroll; i < Math.min(rows.size(), scroll + fits); i++) {
            g.drawString(font, rows.get(i), left + 8, y, TEXT, false);
            y += ROW;
        }
        if (rows.size() > fits) {
            String more = (scroll + 1) + "-" + Math.min(rows.size(), scroll + fits) + " / " + rows.size();
            g.drawString(font, more, left + W - 8 - font.width(more), top + 5, DIM, false);
        }
    }

    private int count(int t) {
        return switch (t) {
            case 0 -> data.getCompound("Rocks").size();
            case 1 -> data.getCompound("Minerals").size();
            case 2 -> data.getList("Finds", Tag.TAG_COMPOUND).size();
            default -> data.getList("Quakes", Tag.TAG_COMPOUND).size();
        };
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int left = (width - W) / 2, top = (height - H) / 2, tw = (W - 2) / TABS.length;
        if (my >= top + 18 && my < top + 31 && mx >= left + 1 && mx < left + 1 + tw * TABS.length) {
            tab = (int) ((mx - left - 1) / tw);
            scroll = 0;
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double delta) {
        scroll -= (int) Math.signum(delta) * 3;
        return true;
    }
}
