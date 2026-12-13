# Grove

A client-only demo mod: press **G** to open a tree that grows on a UI canvas (`Ui.canvas`). It shows what the canvas
can do: pose (push, translate, rotate), clipping to the panel, sliders that redraw live (branch angle and depth), a
season cycle and a regrow button. The tree is generated from a seed by `GroveTree`, so the same seed always gives the
same tree; `GroveTreeCheck` (part of the Gradle `check` task) proves that.

![Grove in summer](media/grove-summer.png)
![Grove in autumn, with falling leaves](media/grove-autumn.png)

Build `./gradlew :examples:grove:jar` and drop `examples/grove/build/libs/grove.jar` into the client's `mods/`. To see
it on the test client:

```sh
ARBOR_CLIENT_MODS=examples/grove/build/libs/grove.jar ARBOR_CLIENT_STEPS=scripts/client-steps-grove.sh scripts/run-test-client.sh
```

The key is configurable (`key` in the mod's config). Code: MIT, like the rest of Arbor.
