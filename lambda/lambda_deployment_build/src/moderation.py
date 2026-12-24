MIN_CONFIDENCE = 0.15

SEVERE_LABELS = {
    "FEMALE_GENITALIA_EXPOSED",
    "MALE_GENITALIA_EXPOSED",
    "ANUS_EXPOSED",
    "FEMALE_BREAST_EXPOSED",
    "BUTTOCKS_EXPOSED"
}

BLUR_LABELS = {
    "MALE_BREAST_EXPOSED",
    "BELLY_EXPOSED",
    "ARMPITS_EXPOSED",
    "FEET_EXPOSED"
}


def detect_content(image_path):
    from nudenet import NudeDetector
    detector = NudeDetector()
    return detector.detect(image_path)


def moderate_detections(detections):
    severe_detected = False
    blur_boxes = []
    nsfw_score = 0.0

    for detection in detections:
        label = detection["class"]
        score = detection["score"]
        box = detection["box"]

        if score < MIN_CONFIDENCE:
            continue

        if label in SEVERE_LABELS:
            severe_detected = True
            nsfw_score = max(nsfw_score, score)

        elif label in BLUR_LABELS:
            blur_boxes.append(box)
            nsfw_score = max(nsfw_score, score)

    if severe_detected:
        action = "REJECT"
        blur_boxes = []
    elif blur_boxes:
        action = "BLUR"
    else:
        action = "ALLOW"

    return {
        "action": action,
        "blur_boxes": blur_boxes,
        "nsfw_score": nsfw_score
    }
