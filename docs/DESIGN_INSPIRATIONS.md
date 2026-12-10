# Design inspirations & visual asset credits

This document separates the product's actual visual direction from repository concept art and records why each reference is used.

## Design thesis

NEXCODE Studio is a focused Android development workspace: technical, precise, and quiet. The interface uses off-black surfaces, restrained sage accents, and the official emerald mark. Decoration must never compete with source code or tool output.

## Visual tokens

| Role | Color | Purpose |
|---|---|---|
| Background | #0F1115 | Main canvas |
| Surface | #14171C | Panels |
| Raised surface | #191D23 | Limited elevation |
| Divider | #292E35 | Panel boundaries |
| Primary text | #E7EAE7 | Main content |
| Secondary text | #929A94 | Supporting labels |
| Action accent | #8FAF8A | Actions and status |
| Brand emerald | #27CB8E / #3EF99E | Official mark and narrowly scoped brand moments |

The emerald gradient belongs to the official mark. It is not a reason to add gradients to every screen. The live interface remains predominantly flat and low-noise.

## Reference decisions

### Creator-provided workspace sketch

The creator's sketch is the primary reference for the main workspace arrangement: WORKSPACE → CODE → AGENT, with the code area in the center. It also informed explicit menu/configuration access and the Linux penguin watermark concept. It is a structural reference, not a source of third-party product branding.

### Early promotional layout

An early four-screen concept was used only for familiar information grouping: assistant, settings, welcome/home, and navigation. Its purple/blue palette, robot mascot, decorative version badge, excessive glow, and bottom-navigation treatment were deliberately rejected. NEXCODE's visual identity is green-on-dark, with Linux/Tux as the Linux-related visual symbol.

### Official NEXCODE icon

The supplied emerald ribbon-shaped “N” artwork is the brand source of truth. Preserve its proportions and colors; do not redraw or recolor it. The original asset and exact source image are included in the full source package under assets/branding/.

### Linux / Tux

Tux is a recognizable symbol of the Linux ecosystem. The specific Pocket Linux illustration in the source package is AI-generated; NEXCODE does not claim ownership of the Tux character itself. The illustration is for documentation or possible future onboarding and is not evidence that a dedicated Linux onboarding screen exists in the current app.

### Promotional artwork

The wide NEXCODE promotional artwork is AI-generated concept art. It is not a screenshot of the running app, not a verified product capture, and not an in-app resource. Never use it as evidence that every visible detail is implemented.

## Repository icon set

The SVGs in assets/icons/ are original documentation icons for workspace, editor, terminal, assistant, MCP, and Linux environment. They use a consistent 64×64 viewBox, rounded linework, sage strokes, and small emerald details. Their presence does not imply that every icon appears in the app UI.

## Inspiration boundaries

- Common IDE patterns such as a project explorer, central editor, terminal, and assistant are interaction conventions; they do not authorize copying another product's identity.
- Do not reproduce third-party logos, mascots, distinctive palettes, or proprietary screenshots.
- Avoid generic purple/blue AI gradients, decorative metric dashboards, card-heavy layouts, and glow effects without a functional purpose.
- Keep promotional artwork clearly labelled and separate from genuine product screenshots.

## Further reading

- Design direction for 1.0.0: design-direction-1.0.0.md
- Redesign decisions and asset hashes: REDESIGN.md
- Asset catalog: ../assets/README.md
