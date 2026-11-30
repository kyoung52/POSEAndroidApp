# Model assets required for posture tracking

The public source package intentionally omits binary model files.

Before starting a camera session, obtain permission to use compatible models and add:

- `pose_landmarker_lite.task` — MediaPipe Pose Landmarker Lite, obtained from the official Google distribution after reviewing its terms.
- `posture_tcn.onnx` — your approved posture model matching `model_spec.json` and the feature extractor.

`model_spec.json` is included as the expected inference contract. Neither model binary is licensed or redistributed by this package. Model binaries are ignored by Git to prevent accidental upload; only change that policy after reviewing the relevant redistribution rights.

The app compiles without these binaries and shows a setup message instead of starting inference. Read the root README for the exact input/output shapes and cloud setup requirements.
