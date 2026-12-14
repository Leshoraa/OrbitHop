# OrbitHop

3D planetary gravity jumper built natively in Kotlin and OpenGL ES 2.0 for Android, created by **Fioren (Leshoraa)**.

## Features

- **Real-Time Relativistic Black Holes:** Precomputed Schwarzschild null-geodesic lookup map combined with Keplerian differential plasma rotation ($\omega \propto r^{-3/2}$), relativistic Doppler beaming, and an anti-aliased photon ring.
- **Einstein Gravitational Lensing:** Real-time screen-space gravitational deflection bends the background starfield, Milky Way dust lane, and spacetime grid around nearby black holes.
- **Roche-Limit Tidal Physics:** Planets caught inside a black hole's tidal zone physically bulge, heat into a molten mantle, shed velocity-stretched plasma debris, spiral inward, and dissolve smoothly into the event horizon.
- **N-Body Velocity Verlet Gravity & Time Dilation:** Smooth gravitational slingshots, Kerr ergosphere frame-dragging, and Schwarzschild time dilation ($\frac{d\tau}{dt} = \sqrt{1 - \frac{r_s}{r}}$) near black holes.
- **Responsive Controls:** Hold and release to launch along the live trajectory arc, tilt the device to steer in mid-air, and tap mid-air for a Phase Boost.
- **Procedural Audio & Lightweight Footprint:** Zero external audio assets (synthesized pipe-organ and sub-bass PCM in memory), strict MVC architecture, ~1.1 MB Release APK, and ~41 MB RAM at 60 fps.

## Requirements

- Android 9.0 (API 28) or higher
- OpenGL ES 2.0
