# Changelog

All notable changes to **Create: Essentials** will be documented in this file.

## [1.3.2]

### Fixed
- **Demagnetizing Rod:** Fixed stray/shifting kinetic shaft rendering bug in `DemagnetizingRodVisual.update()` where adjusting the range slider (or receiving block entity sync updates) with active kinetic input repeatedly re-applied `rotateToFace()` on the Flywheel `RotatingInstance` quaternion.

### Added
- **Brass Tape Measure (Circle Mode):** Added a new Circle Mode for projecting accurate 1:1 integer voxel circle guides with live radius, diameter, and block count HUD readouts (toggle between Cuboid and Circle mode via Sneak + Right-Click when empty; localized in `en_us` and `es_es`).
