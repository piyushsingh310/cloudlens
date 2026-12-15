import os
from PIL import Image, ImageFilter

def load_image(image_path):
    image = image.open(image_path)
    print("large dimensions : ", image.size)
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
    output_format = output_format.upper()

    if output_format in ("JPG", "JPEG"):
        image = image.convert("RGB")
        image.save(output_path,format="JPEG",quality=quality,optimize=True)
    elif output_format == "WEBP":
        image.save(output_path,format="WEBP",quality=quality,method=4)
    else:
        raise ValueError(f"Unsupported image format: {output_format}")
    compressed_size = os.path.getsize(output_path)
    return compressed_size