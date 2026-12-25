
import unittest

from src.moderation import moderate_detections


class TestModeration(unittest.TestCase):

    def test_allow_normal_image(self):
        detections = [
            {
                "class": "FACE_MALE",
                "score": 0.95,
                "box": [10, 20, 50, 60]
            },
            {
                "class": "FEMALE_BREAST_COVERED",
                "score": 0.85,
                "box": [20, 30, 60, 70]
            }
        ]

        result = moderate_detections(detections)

        self.assertEqual(result["action"], "ALLOW")
        self.assertEqual(result["blur_boxes"], [])
        self.assertEqual(result["nsfw_score"], 0.0)

    def test_blur_male_breast_exposed(self):
        detections = [
            {
                "class": "MALE_BREAST_EXPOSED",
                "score": 0.85,
                "box": [10, 20, 50, 60]
            }
        ]

        result = moderate_detections(detections)

        self.assertEqual(result["action"], "BLUR")
        self.assertEqual(len(result["blur_boxes"]), 1)
        self.assertEqual(result["nsfw_score"], 0.85)

    def test_blur_belly_exposed(self):
        detections = [
            {
                "class": "BELLY_EXPOSED",
                "score": 0.75,
                "box": [10, 20, 50, 60]
            }
        ]

        result = moderate_detections(detections)

        self.assertEqual(result["action"], "BLUR")
        self.assertEqual(len(result["blur_boxes"]), 1)

    def test_blur_armpits_exposed(self):
        detections = [
            {
                "class": "ARMPITS_EXPOSED",
                "score": 0.80,
                "box": [10, 20, 50, 60]
            }
        ]

        result = moderate_detections(detections)

        self.assertEqual(result["action"], "BLUR")
        self.assertEqual(len(result["blur_boxes"]), 1)

    def test_blur_feet_exposed(self):
        detections = [
            {
                "class": "FEET_EXPOSED",
                "score": 0.70,
                "box": [10, 20, 50, 60]
            }
        ]

        result = moderate_detections(detections)

        self.assertEqual(result["action"], "BLUR")
        self.assertEqual(len(result["blur_boxes"]), 1)

    def test_reject_exposed_buttocks(self):
        detections = [
            {
                "class": "BUTTOCKS_EXPOSED",
                "score": 0.85,
                "box": [10, 20, 50, 60]
            }
        ]

        result = moderate_detections(detections)

        self.assertEqual(result["action"], "REJECT")
        self.assertEqual(result["blur_boxes"], [])
        self.assertEqual(result["nsfw_score"], 0.85)

    def test_reject_severe_content(self):
        detections = [
            {
                "class": "FEMALE_GENITALIA_EXPOSED",
                "score": 0.95,
                "box": [10, 20, 50, 60]
            }
        ]

        result = moderate_detections(detections)

        self.assertEqual(result["action"], "REJECT")
        self.assertEqual(result["blur_boxes"], [])
        self.assertEqual(result["nsfw_score"], 0.95)

    def test_reject_female_breast_exposed(self):
        detections = [
            {
                "class": "FEMALE_BREAST_EXPOSED",
                "score": 0.90,
                "box": [10, 20, 50, 60]
            }
        ]

        result = moderate_detections(detections)

        self.assertEqual(result["action"], "REJECT")

    def test_reject_takes_priority_over_blur(self):
        detections = [
            {
                "class": "MALE_BREAST_EXPOSED",
                "score": 0.8,
                "box": [10, 20, 100, 100]
            },
            {
                "class": "BUTTOCKS_EXPOSED",
                "score": 0.9,
                "box": [50, 60, 100, 100]
            }
        ]

        result = moderate_detections(detections)

        self.assertEqual(result["action"], "REJECT")
        self.assertEqual(result["blur_boxes"], [])
        self.assertEqual(result["nsfw_score"], 0.9)

    def test_ignore_detection_below_confidence_threshold(self):
        detections = [
            {
                "class": "FEMALE_GENITALIA_EXPOSED",
                "score": 0.10,
                "box": [10, 20, 50, 60]
            }
        ]

        result = moderate_detections(detections)

        self.assertEqual(result["action"], "ALLOW")
        self.assertEqual(result["blur_boxes"], [])
        self.assertEqual(result["nsfw_score"], 0.0)

    def test_detection_at_confidence_threshold(self):
        detections = [
            {
                "class": "MALE_BREAST_EXPOSED",
                "score": 0.15,
                "box": [10, 20, 50, 60]
            }
        ]

        result = moderate_detections(detections)

        self.assertEqual(result["action"], "BLUR")
        self.assertEqual(len(result["blur_boxes"]), 1)


if __name__ == "__main__":
    unittest.main()
