
import os
import tempfile
import unittest

from PIL import Image

from src.image_utils import (
    load_image,
    blur_region,
    compress_image
)


class TestImageUtils(unittest.TestCase):

    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.image_path = os.path.join(
            self.temp_dir.name, "test.png"
        )

        image = Image.new("RGBA", (400, 300), (255, 0, 0, 128))
        image.save(self.image_path)

    def tearDown(self):
        self.temp_dir.cleanup()

    def test_load_image(self):
        image = load_image(self.image_path)
        try:
            self.assertEqual(image.size, (400, 300))
        finally:
            image.close()

    def test_blur_region(self):
        image = Image.new("RGB", (400, 300), "white")
        result = blur_region(image, (50, 50, 100, 100))
        self.assertEqual(result.size, (400, 300))

    def test_jpeg_compression(self):
        output = os.path.join(self.temp_dir.name, "output.jpg")

        with Image.open(self.image_path) as image:
            size = compress_image(image, output, "image/jpeg")

        self.assertTrue(os.path.exists(output))
        self.assertGreater(size, 0)

        with Image.open(output) as result:
            self.assertEqual(result.format, "JPEG")

    def test_png_compression(self):
        output = os.path.join(self.temp_dir.name, "output.png")

        with Image.open(self.image_path) as image:
            size = compress_image(image, output, "image/png")

        self.assertTrue(os.path.exists(output))
        self.assertGreater(size, 0)

        with Image.open(output) as result:
            self.assertEqual(result.format, "PNG")
            self.assertEqual(result.mode, "RGBA")

    def test_webp_compression(self):
        output = os.path.join(self.temp_dir.name, "output.webp")

        with Image.open(self.image_path) as image:
            size = compress_image(image, output, "image/webp")

        self.assertTrue(os.path.exists(output))
        self.assertGreater(size, 0)

        with Image.open(output) as result:
            self.assertEqual(result.format, "WEBP")

    def test_unsupported_format(self):
        output = os.path.join(self.temp_dir.name, "output.bmp")

        with Image.open(self.image_path) as image:
            with self.assertRaises(ValueError):
                compress_image(image, output, "image/bmp")


if __name__ == "__main__":
    unittest.main()
