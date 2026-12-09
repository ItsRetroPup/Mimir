# Mimir Desktop design

Visual authority: Android Mimir's existing "Memory Card Manager" identity, at upstream revision `39617c1a9fb9321671d74c4c21552466af7e2b9c`. This is an adaptation for desktop operation.

- Use the existing Rubik font, launcher artwork, navy surfaces, pale blue foregrounds, and individual tool accent colours. Offer system, light, and dark appearance settings.
- Keep tools in a persistent sidebar with queue/history and settings below them. The sidebar's tool list scrolls on shorter windows.
- Start each tool with native file/folder selection and a short explanation. After scanning, collapse setup into an editable folder summary so the review table gets the remaining window space.
- Make filenames, source paths, target paths, file sizes, conflicts, and destructive choices visible. Provide filtering, name sorting, selection, and a separate confirmation before queue submission.
- Keep current job progress visible across tools. Queue history explains failures and offers the output folder after success. Never display fabricated progress or projected savings as measured results.
- Use Material controls and outlined icons, keyboard navigation, clear selected/disabled/error states, and scalable text. Minimum desktop window is 900 × 620; validate the packaged app at Steam Deck's 1280 × 800 resolution.

No rendered UI review has yet been performed; see docs/VALIDATION.md.
