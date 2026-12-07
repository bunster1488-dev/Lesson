# Lesson Visual Engine · VisualSpec v1

A scene is stored as validated data. Its kind selects a local constructor, controls, and construction stages. Chat response blocks and Study Pack content use `VISUAL`; Smart Today can schedule a saved visual block as an explanation, and LessCalc can open a supported graph in the same scene card. The ordinary text and calculator modes remain available.

## First implementation

| Area | Supported in v1 |
| --- | --- |
| Plane geometry | Point, line, segment, angle, triangle, circle, regular polygon, square, rectangle and the Pythagorean theorem. Squares and rectangles have editable side lengths, computed area and perimeter, and a switch for both diagonals. |
| Solid geometry | Cube, rectangular prism, regular prism and pyramid, cylinder, cone and sphere. Rotation and zoom, horizontal cross-sections, exposed hidden edges and face selection on polyhedra. Diagonals on boxes and regular polygons. |
| Functions | Existing LessCalc polynomial graph engine, through degree two, with optional editable coefficients. Pan and zoom use the existing coordinate renderer. |
| Scene interaction | Parameters have local bounds. The renderer computes areas, volume and the geometry. Optional VISUAL controls select supported tools. Up to three captions describe local construction stages. |
| Persistence | Chat scenes stay in the existing chat snapshot. Study Pack visuals use its existing storage. Explicitly saved scenes include the current parameters, viewport, selected face and construction state in a local library. The separate library is outside the portable backup. |

The parser enforces a version, an allowed scene kind, parameter ranges and file-size limits from the existing structured AI response parser. Graph expressions run only through LessCalc's bounded grammar. Model text cannot execute code or supply arbitrary dependency graphs. Arbitrary vertex lists, nonhorizontal section planes, higher-degree and transcendental graphs, physical simulations, timelines and molecules are outside v1.

## Use in Lesson

Open AI Chat, choose a configured model, and ask a visual question. The Visualize chip also routes the next question to the visual prompt. Select a solid face or show a section and choose Ask about this to attach the current scene to a follow-up. Save keeps the scene and its controls in AI Chat → Saved visuals, available after restarting offline.

For a square with a 5 cm side, the response spec is `{"version":1,"kind":"SQUARE","parameters":{"a":5},"unit":"cm"}`. A `RECTANGLE` uses `a` and `b` for side lengths and can set `"diagonals":true` to display both diagonals when the card opens. Either kind accepts `mm`, `cm`, `dm`, or `m` as an optional unit. Lesson recalculates the measurements when a side changes.

## Rendering choices

Compose Canvas supplies the 2D drawing surface. The solid renderer projects a bounded local mesh onto that surface, sorts faces by depth and classifies edges. The cylinder, cone and sphere tessellate their display geometry, while their reported dimensions and measurements use geometric formulas. This avoids a new GPU renderer, native binaries and a separate Surface lifecycle for the first visual library. [Compose drawing](https://developer.android.com/develop/ui/compose/graphics/draw/overview)

Filament provides GPU-based 3D and Android Surface integration. Its Android release notes document the API 21 minimum from v1.50.5. It is a candidate for later scenes with complex meshes and lighting. This implementation keeps minSdk 26 unchanged. Frame-rate and memory overhead for a Filament variant have yet to be measured on the target phones. [Filament Android integration](https://github.com/google/filament#android) · [Filament release notes](https://github.com/google/filament/blob/main/RELEASE_NOTES.md#v1505)


## Verification

- Debug APKs and the instrumented test APK assembled. All 316 JVM tests passed.
- Android 16 / API 36, x86_64, APK SHA-256 `aa6528adf87bf0ffe6383652d3a607733144c01456190cdbdf4e90d3508e4093` matched the installed base APK. Five instrumented tests passed. The new chat regression opened a stored visual directly in a narrow viewport and requested its local cross-section through the standard composer. The scene test rotated a cube, changed its edge to 6, enabled its section, checked the local volume of 216, saved its state and opened the full-screen view. LessCalc opened and scaled a quadratic. Study Pack resumed a saved exam and Smart Today persisted explicit homework completion.
- With the emulator network disabled, after force stop and relaunch of Lesson, the existing AI Chat → Saved visuals entry reopened the cube with the same projected section and edge length of 6. The screenshots of the saved cube are from the verified APK. The reopened scene comes from the test fixture.

### Provider checks

The final APK used the existing on-device Qwen2.5 0.5B Instruct catalog model in the standard AI Chat with no active network. Each of the six prompts produced a validated scene in a fresh chat.

| Request | Validated result |
| --- | --- |
| Draw a cube. | `CUBE` |
| Draw a pyramid. | `PYRAMID` |
| Draw a triangle. | `TRIANGLE` |
| Draw a circle. | `CIRCLE` |
| Plot y = x^2. | `GRAPH`, expression `y=x^2` |
| Explain the Pythagorean theorem visually. | `PYTHAGORAS` |

The cube was visible as an interactive response in the standard chat. “Show its cross-section” in that same chat kept the generated solid and enabled its horizontal section locally. The first model response took nearly four minutes on this emulator including a cold load. The pyramid also took several minutes. The later four inference runs completed in 4–8 seconds after submission. These observations are specific to this run. In the generated Pythagorean scene, the last construction step showed all three squares and 4² + 3² = 25. Moving the leg slider to 8.24 recalculated the sum to 48061/625 without a new chat turn. Ask about this opened the composer with the active construction step and attached scene. Cloud-provider behavior and performance on physical low-end Android hardware remain unverified.

The prior build omitted a section in model output and rejected the first pyramid response. The final path handles explicit requests to show a previous solid's horizontal section deterministically and supplies the small local model with a shorter schema example for explicitly named common scenes.
