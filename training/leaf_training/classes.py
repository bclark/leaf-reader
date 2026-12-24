"""Detector classes. The order is the model's class index and must never be reshuffled.

Index 0 stays `panel` and index 1 stays the speech-balloon class, which is what the shared
`YoloPanelDecoder` already reads as panel and text. `caption` and `sfx` are new and are ignored
by the app until its decoder is taught about them.
"""

CLASSES = ("panel", "balloon", "caption", "sfx")
CLASS_INDEX = {name: i for i, name in enumerate(CLASSES)}
INPUT_SIZE = 640
PAD_VALUE = 114  # gray letterbox padding, same as the app's preprocessing
