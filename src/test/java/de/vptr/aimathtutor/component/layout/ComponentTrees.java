package de.vptr.aimathtutor.component.layout;

import java.util.stream.Stream;

import com.vaadin.flow.component.Component;

/** Test helper: walks the component tree below a root. */
public final class ComponentTrees {

    private ComponentTrees() {
    }

    /** The root and every component below it, of the given type, in document order. */
    public static <T extends Component> Stream<T> descendants(final Component root, final Class<T> type) {
        return Stream.concat(Stream.of(root), root.getChildren().flatMap(c -> descendants(c, Component.class)))
                .filter(type::isInstance).map(type::cast);
    }
}
