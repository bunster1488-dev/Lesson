# LessCalc solver

The separate solver uses the scan, verify, solve, and learn flow as a product reference. Lesson keeps its own native layout and preserves regular calculator navigation. [Photomath product overview](https://photomath.com/)

## Dependencies and OCR

| Candidate | Compatibility and decision |
|---|---|
| [Symja](https://github.com/axkr/symja_android_library/blob/master/readme.md) | JVM CAS with an Android example. Parser/external/core modules are LGPL and other modules are GPL. Broad symbolic coverage, transitive dependencies, and compliance work exceed the bounded first release. |
| [Hipparchus](https://github.com/Hipparchus-Math/hipparchus) | Apache-2.0 JVM numerical toolkit with exact `BigFraction`. It does not supply the symbolic tutoring traces, the input language, or the solution-set validation required here. |
| Lesson Math Engine | Bounded Kotlin AST and exact `BigInteger` rationals. Native Android build without an additional CAS dependency or arbitrary evaluation. |
| Built-in PaddleOCR | Existing PP-OCRv6 tiny line recognition through the bundled Android ONNX path. Three ONNX files total 8,743,083 bytes, alongside vocabulary and metadata. That figure excludes the native runtime, bitmap buffers and inference allocations. This pipeline has no dedicated decoder for mathematical layout. Fraction bars, scripts, and handwriting require particular care in the editable confirmation screen. |
| [PP-FormulaNet-S](https://huggingface.co/PaddlePaddle/PP-FormulaNet-S/tree/main) | Apache-2.0 dedicated formula recognition. Publisher lists 232 MB for the weights and 238 MB for the repository. Those are storage sizes. The Paddle 3 formula decoder and preprocessing are separate from Lesson's ONNX line OCR. Android latency and peak memory are unmeasured. |
| [pix2tex / LaTeX-OCR](https://github.com/lukas-blecher/LaTeX-OCR/releases/tag/v0.0.1) | The MIT code and CC BY-NC-SA upstream checkpoint have different terms. The publisher describes a Python/PyTorch pipeline. An Android ONNX pipeline would require a compatible encoder, decoder loop, tokenizer and preprocessing, plus device benchmarks and weight-distribution review. |

The app exposes only its existing on-device OCR and explicitly enabled Vision provider. The chosen crop is shown for review. Results remain editable until confirmed. No dedicated model from this research is advertised as installed or supported. [Formula recognition runtime requirements](https://www.paddleocr.ai/v3.1.1/en/version3.x/module_usage/formula_recognition.html), [ONNX Runtime mobile constraints](https://onnxruntime.ai/docs/tutorials/mobile/)

## Input and resource limits

Use explicit parentheses for nested fractions, `sqrt(...)` for square roots, `root(n; ...)` for other degrees, and a semicolon between equations in a system. The solver checks at most 256 characters, 160 tokens and 32 levels of expression nesting. Intermediate symbolic polynomials are bounded at degree eight and exact rational components at 1024 bits. Exponents must be integers between −16 and 16. Longer recognized drafts can still be edited before solving.

For photos, handwriting and scans, the editable transcript is the source of truth once confirmed. On-device line OCR can lose the layout of fraction bars, powers and multiline systems. Cloud Vision sends only the confirmed crop to the currently configured provider. Both recognition paths retain the same review step.

## Verification contract

The deterministic engine owns the answer, domain restrictions, rule IDs and transformations. AI comments may refer to existing step indices and add explanatory prose. They cannot replace the verified formulas or answer. Structural alignment and filtering are checked locally. The truth of arbitrary model prose cannot be proven by the application.

| First-release support | Verification and boundary |
|---|---|
| Arithmetic, percentages, fractions | Exact rational operations. Local real arithmetic checks division, integer exponents and domains. |
| Radicals | Exact real square roots and exact perfect integer-degree roots within the engine bounds. Expressions involving unrelated radical fields may be rejected. |
| Expansion and simplification | Bounded polynomial expansion and rational cancellation. Original denominator restrictions remain visible. |
| Equations | One-variable linear and quadratic equations, including rational forms that reduce to degree two or less. Candidate roots are substituted back into the original problem. Complex solutions, arbitrary radical equations and higher degrees are outside this release. |
| Systems and inequalities | Real two-by-two linear systems with constant denominators. One-variable inequalities that reduce to linear comparisons, with original exclusions and sign reversal where needed. General nonlinear systems and inequalities remain outside scope. |
| Graphs | Numeric plotting for single-variable linear and quadratic polynomials, with pinch scaling and panning. A graph is an illustration and does not certify roots. |
| Other classes | Trigonometry, logarithms, general factorization, geometry, derivatives, limits and integrals are not represented as solved. |
