from nudenet import NudeDetector

detector = NudeDetector()

SEVERE_LABELS = {
    "FEMALE_GENITALIA_EXPOSED",
    "MALE_GENITALIA_EXPOSED",
    "ANUS_EXPOSED",
    "FEMALE_BREAST_EXPOSED"
}

BLUR_LABELS = {
    "BUTTOCKS_EXPOSED"
}

def detect_content(image_path):
    detections = detector.detect(image_path)
    return detections

def moderate_detections(detections):
    severe_detected = False
    blur_boxes = []
    nsfw_score = 0.0

    for detection in detections:
        label = detection["class"]
        score = detection["score"]
        box = detection["box"]

        if label in SEVERE_LABELS:
            severe_detected = True
        elif label in BLUR_LABELS:
            blur_boxes.append(box)

        if label in SEVERE_LABELS or label in BLUR_LABELS:
            nsfw_score = max(nsfw_score, score)

    if severe_detected:
        action = "REJECT"
    elif blur_boxes:
        action = "BLUR"
    else:
        action = "ALLOW"
    return {
        "action": action,
        "blur_boxes": blur_boxes,
        "nsfw_score": nsfw_score
    }