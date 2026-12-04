# Gaming backgrounds

In **Settings → Appearance → Ambient background**, select **Gaming symbols**. Settings save as you adjust them and are included in saved presets and validated theme JSON exports. Older version-1 themes receive defaults for the new fields.

- **Symbols:** mixed, consoles or games. The bundled set contains 12 SVG outlines: Atari, Dreamcast, GameCube, Nintendo 64, PlayStation, handheld, Pac-Man, ghost, mushroom, Triforce, invader and controller. GameCube and Nintendo 64 use the user's corrected vector assets, normalized into the shared scene coordinates.
- **Movement:** Float eases back and forth; Bounce reflects off the scene edges. Both support gentle rotation.
- **Symbol colours:** Follow theme uses the main and highlight colours. Custom colours accepts two six-digit hex colours independently of the interface. Colour cycle moves through hues.
- **Sliders:** intensity, motion speed, density (4–28), size, glow, visibility, rotation and panel opacity. Lower panel opacity makes the symbols more visible through cards.
- **Comfort:** Reduce motion, low-power mode or zero speed freezes decoration. Android's disabled system animation setting is also honoured. Animation pauses outside the resumed frontend and is capped at 30 updates per second.

The connected Windows companion receives presentation settings through its existing authenticated, certificate-pinned status connection, normally within the next five-second idle refresh. Changes wait while a transfer occupies the connection. It uses the same bundled SVG paths, colours and motion rules, scaled to its window. Animation phase is local: symbols do not have to occupy the exact same position on both screens at the same moment.

Windows also pauses animation when hidden/minimized or when Windows client-area animation is disabled. Older phones still supply their existing flat palette; malformed or unreadable background settings fall back to that palette. Disconnecting/switching consoles clears the previous scene.

Only bounded presentation fields are shared. No credentials, file paths or theme names are added to the status payload. SVG assets are bundled, with no remote SVG loading or arbitrary SVG import. See `shared/gaming-background/NOTICE.txt` and `THIRD_PARTY_NOTICES.md` for ownership/attribution.

Android rasterizes the twelve monochrome outlines once into a bounded 512-pixel texture cache, then tints and rotates those textures. Glow preparation runs off the UI thread and coalesces slider changes. A separate drawing layer isolates background invalidation from foreground controls, following Android's [graphics-layer guidance](https://developer.android.com/develop/ui/compose/graphics/draw/modifiers). Windows caches frozen image masks from the same source vectors. Per-frame path parsing and repeated glow stroking are removed; reduced-motion and hidden-window behavior remains unchanged.

The background decorates RetrOS and its companion; external emulators continue to draw their own game screens. Further GameNative/Winlator integration remains deferred in [the PC subsystem notes](pc-subsystem.md).

## Background Studio

Settings → Background Studio provides eight presets, five tabbed sections and all 632 supplied SVGs in 62 packs. Pack selection can follow the current system/game through an offline map or remain manual. Appearance, glow, palette, size range, count, depth, vignette, motion, rotation and content fading are adjustable. Settings are debounced; JSON import/export is bounded. The Windows companion inherits only presentation settings and resolved pack identifiers, never game names or account data.

Visible SVGs become cached raster masks off the Android main thread. The cache holds at most 64 entries. Battery/low-memory mode caps 12 icons and 15 FPS; balanced caps 32/30 FPS; high caps 48/60 FPS. Reduced motion, static mode and lifecycle pause stop animation. Cumulative frame deadlines avoid 30 FPS accidentally becoming 21 FPS on 64 Hz displays. OPPO balanced 24-icon evidence measures 30.03 FPS; Android's frame-deadline report remains high (median 25 ms, GPU 4 ms), so zero-jank/60 FPS or low-end physical qualification is not claimed.
