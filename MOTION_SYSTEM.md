# Lesson motion

Dock drag follows the finger and deforms by velocity. Release uses a single spring. Keep each icon's motion specific to its content. The menu rows use a short stagger. Preserve the existing reduced-motion behavior for custom effects and check platform sheet transitions separately.

Overflow menus move from their button with a spring. The highlight fades in at first contact, then slides between enabled rows. Nested choices reserve their height once and reveal it with clipped, translated layers while the popup keeps the same measured size. Keep fast menu scrolling, confirm selection on release, and respect the app's vibration and reduced-motion settings.

Reference and verification history: [docs/MOTION.md](docs/MOTION.md).
