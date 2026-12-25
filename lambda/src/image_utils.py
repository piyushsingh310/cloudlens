from PIL import Image, ImageFilter, ImageOps
import os
import logging

logger = logging.getLogger(__name__)

def load_image(image_path):
    image = Image.open(image_path)
    image = ImageOps.exif_transpose(image)

    print("Image dimensions:", image.size)
    logger.info("Image loaded successfully: width=%s, height=%s",image.width,image.height)

    return image

def blur_region(image, box, radius=15):
    x, y, width, height = box

    left = int(x)
    top = int(y)
    right = int(x + width)
    bottom = int(y + height)

    image_width, image_height = image.size

    left = max(0, left)
    top = max(0, top)
    right = min(image_width, right)
    bottom = min(image_height, bottom)

    if right <= left or bottom <= top:
        return image

    region = image.crop((left, top, right, bottom))

    blurred_region = region.filter(
        ImageFilter.GaussianBlur(radius=radius)
    )

    image.paste(blurred_region, (left, top))

    return image

def censor_image(image):
    censored = Image.new("RGB", image.size, (0, 0, 0))

    return censored

def compress_image(image, output_path, output_format, quality=80):
    output_format = output_format.upper().replace("IMAGE/", "")

    if output_format in ("JPG", "JPEG"):
        image = image.convert("RGB")
        image.save(output_path, format="JPEG", quality=quality, optimize=True)

    elif output_format == "WEBP":
        image.save(output_path, format="WEBP", quality=quality, method=4)

    elif output_format == "PNG":
        image.save(output_path, format="PNG", optimize=True)

    else:
        raise ValueError(f"Unsupported image format: {output_format}")

    return os.path.getsize(output_path)