
import os
import io

import numpy as np
import onnxruntime
from PIL import Image


LABELS = [
    "FEMALE_GENITALIA_COVERED",
    "FACE_FEMALE",
    "BUTTOCKS_EXPOSED",
    "FEMALE_BREAST_EXPOSED",
    "FEMALE_GENITALIA_EXPOSED",
    "MALE_BREAST_EXPOSED",
    "ANUS_EXPOSED",
    "FEET_EXPOSED",
    "BELLY_COVERED",
    "FEET_COVERED",
    "ARMPITS_COVERED",
    "ARMPITS_EXPOSED",
    "FACE_MALE",
    "BELLY_EXPOSED",
    "MALE_GENITALIA_EXPOSED",
    "ANUS_COVERED",
    "FEMALE_BREAST_COVERED",
    "BUTTOCKS_COVERED",
]


def resize_bilinear_opencv_style(image, target_size):
    """
    NumPy implementation of OpenCV-style INTER_LINEAR resizing.
    Uses half-pixel coordinate mapping and border clamping.
    """

    src_h, src_w = image.shape[:2]

    x = (np.arange(target_size, dtype=np.float32) + 0.5)
    x = x * (src_w / target_size) - 0.5

    y = (np.arange(target_size, dtype=np.float32) + 0.5)
    y = y * (src_h / target_size) - 0.5

    x = np.maximum(x, 0)
    y = np.maximum(y, 0)

    x0 = np.floor(x).astype(np.int32)
    y0 = np.floor(y).astype(np.int32)

    x1 = np.minimum(x0 + 1, src_w - 1)
    y1 = np.minimum(y0 + 1, src_h - 1)

    wx = (x - x0)[None, :, None]
    wy = (y - y0)[:, None, None]

    top = (
        image[y0[:, None], x0[None, :]] * (1 - wx)
        + image[y0[:, None], x1[None, :]] * wx
    )

    bottom = (
        image[y1[:, None], x0[None, :]] * (1 - wx)
        + image[y1[:, None], x1[None, :]] * wx
    )

    resized = top * (1 - wy) + bottom * wy

    return np.clip(np.rint(resized), 0, 255).astype(np.uint8)


def read_image(image_path, target_size=320):

    if isinstance(image_path, np.ndarray):
        image = Image.fromarray(image_path)

    elif isinstance(image_path, bytes):
        image = Image.open(io.BytesIO(image_path))

    elif isinstance(image_path, str):
        image = Image.open(image_path)

    elif hasattr(image_path, "read"):
        image = Image.open(image_path)

    else:
        raise ValueError("Unsupported image input")

    image = image.convert("RGB")

    original_width, original_height = image.size

    max_size = max(original_width, original_height)

    x_pad = max_size - original_width
    y_pad = max_size - original_height

    rgb = np.asarray(image, dtype=np.uint8)

    padded = np.zeros(
        (max_size, max_size, 3),
        dtype=np.uint8
    )

    padded[:original_height, :original_width] = rgb

    resized_array = resize_bilinear_opencv_style(
        padded,
        target_size
    )

    # Original NudeNet pipeline ultimately feeds BGR data
    # into ONNX Runtime after its two channel conversions.
    bgr = resized_array[:, :, ::-1].copy()

    input_blob = bgr.transpose(2, 0, 1)[None].astype(np.float32)
    input_blob /= 255.0

    return (
        input_blob,
        x_pad,
        y_pad,
        original_width,
        original_height,
    )


def calculate_iou(box, boxes):

    x1 = np.maximum(box[0], boxes[:, 0])
    y1 = np.maximum(box[1], boxes[:, 1])

    x2 = np.minimum(
        box[0] + box[2],
        boxes[:, 0] + boxes[:, 2]
    )

    y2 = np.minimum(
        box[1] + box[3],
        boxes[:, 1] + boxes[:, 3]
    )

    intersection = (
        np.maximum(0, x2 - x1)
        * np.maximum(0, y2 - y1)
    )

    area_a = box[2] * box[3]
    area_b = boxes[:, 2] * boxes[:, 3]

    union = area_a + area_b - intersection

    return intersection / np.maximum(union, 1e-9)


def non_maximum_suppression(
    boxes,
    scores,
    score_threshold=0.25,
    iou_threshold=0.45
):

    if len(boxes) == 0:
        return []

    boxes = np.asarray(boxes, dtype=np.float32)
    scores = np.asarray(scores, dtype=np.float32)

    valid = np.where(scores > score_threshold)[0]

    order = valid[np.argsort(scores[valid])[::-1]]

    selected = []

    while len(order) > 0:

        current = order[0]
        selected.append(current)

        remaining = order[1:]

        if len(remaining) == 0:
            break

        ious = calculate_iou(
            boxes[current],
            boxes[remaining]
        )

        order = remaining[ious <= iou_threshold]

    return selected


def postprocess(
    output,
    x_pad,
    y_pad,
    original_width,
    original_height,
    model_width,
    model_height
):

    outputs = np.transpose(np.squeeze(output[0]))

    rows = outputs.shape[0]

    boxes = []
    scores = []
    class_ids = []

    for i in range(rows):

        classes_scores = outputs[i][4:]
        max_score = np.amax(classes_scores)

        if max_score >= 0.2:

            class_id = np.argmax(classes_scores)

            x, y, w, h = outputs[i][0:4]

            x = x - w / 2
            y = y - h / 2

            x = x * (original_width + x_pad) / model_width
            y = y * (original_height + y_pad) / model_height

            w = w * (original_width + x_pad) / model_width
            h = h * (original_height + y_pad) / model_height

            x = max(0, min(x, original_width))
            y = max(0, min(y, original_height))

            w = min(w, original_width - x)
            h = min(h, original_height - y)

            class_ids.append(class_id)
            scores.append(max_score)
            boxes.append([x, y, w, h])

    indices = non_maximum_suppression(
        boxes,
        scores,
        score_threshold=0.25,
        iou_threshold=0.45
    )

    detections = []

    for i in indices:

        x, y, w, h = boxes[i]

        detections.append({
            "class": LABELS[class_ids[i]],
            "score": float(scores[i]),
            "box": [
                int(x),
                int(y),
                int(w),
                int(h)
            ],
        })

    return detections


class NudeDetector:

    def __init__(
        self,
        model_path=None,
        inference_resolution=320
    ):

        if model_path is None:
            model_path = os.path.join(
                os.path.dirname(__file__),
                "320n.onnx"
            )

        self.onnx_session = onnxruntime.InferenceSession(
            model_path
        )

        self.input_width = inference_resolution
        self.input_height = inference_resolution

        self.input_name = (
            self.onnx_session.get_inputs()[0].name
        )

    def detect(self, image_path):

        (
            preprocessed_image,
            x_pad,
            y_pad,
            original_width,
            original_height,
        ) = read_image(
            image_path,
            self.input_width
        )

        outputs = self.onnx_session.run(
            None,
            {
                self.input_name: preprocessed_image
            }
        )

        return postprocess(
            outputs,
            x_pad,
            y_pad,
            original_width,
            original_height,
            self.input_width,
            self.input_height
        )
