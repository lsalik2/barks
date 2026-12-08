package net.slk.barks.client.skin;

import java.util.Objects;
import net.slk.barks.client.style.BubbleBox;
import net.slk.barks.client.style.BubbleMetrics;
import net.slk.barks.client.style.BubblePainter;
import net.slk.barks.client.style.BubbleStyle;
import net.slk.barks.client.style.Opening;
import net.slk.barks.client.style.SkinPainter;
import net.slk.barks.client.style.TabLook;

/**
 * The look of a skin: its art fitted to each bubble by {@link SkinPainter}, handed over as one image, and its text as the
 * file says. Its name tab ({@link #tab}) is Barks's own in the skin's colours, which a skin without tab art is painted
 * with; the name on it is in the tab art's colour, or the text's for a skin without tab art.
 */
public final class SkinStyle implements BubbleStyle {
    private final Skin skin;
    private final TabLook tab;

    /**
     * The style of {@code skin}.
     *
     * @param skin the skin
     */
    public SkinStyle(Skin skin) {
        this.skin = Objects.requireNonNull(skin, "skin");
        this.tab = SkinPainter.tab(skin);
    }

    /** The skin it draws. */
    public Skin skin() {
        return skin;
    }

    @Override
    public BubbleMetrics paint(BubbleBox box, BubblePainter painter) {
        return SkinPainter.paint(skin, box, painter);
    }

    @Override
    public Opening opening(BubbleBox box) {
        return SkinPainter.opening(skin, box, false);
    }

    @Override
    public int textColor() {
        return skin.spec().text().color();
    }

    @Override
    public boolean textShadow() {
        return skin.spec().text().shadow();
    }

    /**
     * Returns Barks's own name tab in the skin's colours, which only a skin without tab art is painted with. The name on
     * any tab is in its {@link TabLook#nameColor}: the tab art's text colour, or the text's for a skin without tab art.
     * The name is never in capitals.
     *
     * @return the tab's look
     */
    @Override
    public TabLook tab() {
        return tab;
    }

    @Override
    public boolean lightBackground() {
        return skin.spec().text().light();
    }

    @Override
    public boolean centredText() {
        return skin.spec().text().centered();
    }

    @Override
    public String toString() {
        return "SkinStyle[" + skin.id() + "]";
    }
}
