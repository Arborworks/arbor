package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Node;
import dev.danielstephenson.arbor.api.Ui;
import java.util.ArrayList;
import java.util.List;

/** Converts between the API's {@link Node} tree (what a mod writes) and the wire tree ({@link UiWire.Node}). */
final class UiTrees {
    private UiTrees() {}

    /** The wire form of {@code n}; ids that a kind does not carry (labels, layouts) are left empty. */
    static UiWire.Node toWire(Node n) {
        UiWire.Kind kind = switch (n.kind()) {
            case COLUMN -> UiWire.Kind.COLUMN;
            case ROW -> UiWire.Kind.ROW;
            case GRID -> UiWire.Kind.GRID;
            case FRAME -> UiWire.Kind.FRAME;
            case LABEL -> UiWire.Kind.LABEL;
            case BUTTON -> UiWire.Kind.BUTTON;
            case TEXT_FIELD -> UiWire.Kind.TEXT_FIELD;
            case SPACER -> UiWire.Kind.SPACER;
            // sliders, toggles, images, canvases and the rest are client-only for now: a server screen is refused
            default -> throw new UiWire.WireException("a server screen cannot carry a " + n.kind() + " node yet");
        };
        List<UiWire.Node> kids = new ArrayList<>();
        for (Node c : n.children()) {
            kids.add(toWire(c));
        }
        return UiWire.Node.of(kind).edit()
                .id(n.id() == null ? "" : n.id())
                .text(n.text() == null ? "" : n.text())
                .hint(n.hint() == null ? "" : n.hint())
                .columns(n.columns())
                .size(n.width(), n.height())
                .children(kids)
                .build();
    }

    /** The API form of a wire tree; a wire kind that the U1 builder cannot show is a {@link UiWire.WireException}. */
    static Node fromWire(UiWire.Node n) {
        Node[] kids = n.children().stream().map(UiTrees::fromWire).toArray(Node[]::new);
        Node out = switch (n.kind()) {
            case COLUMN -> Ui.column(kids);
            case ROW -> Ui.row(kids);
            case GRID -> Ui.grid(Math.max(1, n.columns()), kids);
            case FRAME -> {
                if (kids.length != 1) {
                    throw new UiWire.WireException("a frame needs exactly one child");
                }
                yield Ui.frame(kids[0]);
            }
            case LABEL -> Ui.label(n.text());
            case BUTTON -> Ui.button(n.id(), n.text());
            case TEXT_FIELD -> Ui.textField(n.id(), n.hint(), n.text());
            case SPACER -> Ui.spacer(n.width(), n.height());
            default -> throw new UiWire.WireException("this client cannot show " + n.kind() + " yet");
        };
        if (n.width() > 0 && n.kind() != UiWire.Kind.SPACER) {
            out = out.width(n.width());
        }
        if (n.height() > 0 && n.kind() != UiWire.Kind.SPACER) {
            out = out.height(n.height());
        }
        return out;
    }
}
