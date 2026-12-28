# Native AI Motion Tracker: plan and handover

Offline Android (Kotlin) mocap for game development. Target phone: Galaxy S25 Ultra.

## Done (v0.3: WebView UI, mannequin preview (web/rig.js), landscape, trim/smoothing, GLB export)
Video pick, trim, MediaPipe Pose (heavy) on one person, toggles for travel and turning, JSON export. APK built by GitHub Actions.

## Next, in order
1. Skeleton preview over video; person detection and tap to select; auto-suggest people present in most frames; cut detection.
2. Smoothing (One Euro), foot locking, gravity/floor alignment, real root motion in metres, height/sit modes.
3. Retarget to Mixamo skeleton (tools/bonemap.py); export GLB, then FBX (binary or ASCII writer, must be tested in Blender/Unity); apply to chosen character.
4. Mark bad limbs and re-process only those ranges with a slower, stronger model.
5. Live capture: main camera, ultrawide as fallback, no AI; save raw, post-process later.
6. First-person arms mode. Later: Windows.

## AI role
- Pose models make the joints. A small vision-language model (Qwen3.5 2B first) only picks/re-finds the subject and flags bad frame ranges as JSON.
- A language model does not clean joint numbers well. Motion enhancement should be a small temporal network (denoise/fill gaps), trained on a PC or free cloud notebook from clean animations plus added noise and occlusion.

## Rig
Base file has 65 joints with UE-style names, not Mixamo names; 72 animations. app/src/main/assets/mannequin.glb is the base file with animations removed.
