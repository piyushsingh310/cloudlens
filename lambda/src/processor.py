import os
import boto3
import tempfile
import logging

from .backend_client import BackendClient, BackendHTTPError
from .image_utils import load_image, blur_region, compress_image
from .moderation import detect_content, moderate_detections

logger = logging.getLogger(__name__)

s3 = boto3.client("s3")


def download_image(bucket_name, object_key, local_path):
    s3.download_file(bucket_name, object_key, local_path)
    return local_path


def upload_image(bucket_name, object_key, local_path, content_type):
    s3.upload_file(
        local_path,
        bucket_name,
        object_key,
        ExtraArgs={"ContentType": content_type}
    )


def process_local_image(image_path, output_path, output_format, original_size):
    image = load_image(image_path)

    with tempfile.NamedTemporaryFile(
        suffix=".png",
        delete=False
    ) as temp_file:
        detection_path = temp_file.name

    try:
        image.save(detection_path, format="PNG")
        detections = detect_content(detection_path)
    finally:
        if os.path.exists(detection_path):
            os.remove(detection_path)

    moderation = moderate_detections(detections)

    logger.info("Content moderation completed: action=%s, nsfw_score=%.3f",moderation["action"],moderation["nsfw_score"])
    
    if moderation["action"] == "REJECT":
        return moderation

    elif moderation["action"] == "BLUR":
        for box in moderation["blur_boxes"]:
            image = blur_region(image, box)

    compressed_size = compress_image(
        image,
        output_path,
        output_format
    )

    if compressed_size >= original_size:
        logger.warning("Compressed image is not smaller than original. ""Using high-quality fallback.")

        if output_format in ("image/jpeg", "image/jpg"):
            image.convert("RGB").save(
                output_path,
                format="JPEG",
                quality=95,
                optimize=True
            )

        elif output_format == "image/webp":
            image.save(
                output_path,
                format="WEBP",
                lossless=True,
                method=4
            )

        elif output_format == "image/png":
            image.save(
                output_path,
                format="PNG",
                optimize=True
            )

        compressed_size = os.path.getsize(output_path)

    return {
        "action": moderation["action"],
        "nsfw_score": moderation["nsfw_score"],
        "compressed_size_bytes": compressed_size
    }


def process_image(raw_object_key):
    backend = BackendClient()

    logger.info("Requesting processing claim from backend: object_key=%s",raw_object_key)

    try:
        claim = backend.claim(raw_object_key)

    except BackendHTTPError as error:
        if error.status_code == 409:
            raise
        elif error.status_code == 410:
            return {"status": "SKIPPED"}
        else:
            raise

    if not claim["claimed"]:
        outcome = claim["outcome"]

        logger.info("Processing skipped by backend: object_key=%s, outcome=%s",raw_object_key,outcome)

        if outcome in (
            "ALREADY_PROCESSING",
            "ALREADY_COMPLETED",
            "ALREADY_FAILED"
        ):
            return {
                "status": "SKIPPED",
                "outcome": outcome
            }

        raise ValueError(f"Unexpected claim outcome: {outcome}")

    attempt_token = claim["attemptToken"]
    file_type = claim["fileType"]
    original_size = claim["originalSizeBytes"]
    raw_object_key = claim["rawObjectKey"]

    # Recover an earlier successful processing attempt.
    if claim["finalizationPending"]:

        logger.info("Recovering pending backend finalization: media_id=%s",claim["mediaId"])
        compressed_object_key = claim["compressedObjectKey"]
        compressed_size = claim["compressedSizeBytes"]

        backend.complete({
            "rawObjectKey": raw_object_key,
            "compressedObjectKey": compressed_object_key,
            "originalSizeBytes": original_size,
            "compressedSizeBytes": compressed_size,
            "attemptToken": attempt_token
        })

        logger.info(
            "Recovered image successfully finalized: media_id=%s",
            claim["mediaId"]
        )

        return {
            "status": "COMPLETED",
            "raw_object_key": raw_object_key,
            "compressed_object_key": compressed_object_key,
            "compressed_size_bytes": compressed_size
        }

    bucket_name = os.environ.get("CLOUDLENS_S3_BUCKET")

    if not bucket_name:
        raise ValueError("CLOUDLENS_S3_BUCKET is not configured")

    extension = {
        "image/jpeg": "jpg",
        "image/png": "png",
        "image/webp": "webp"
    }[file_type]

    local_path = f"/tmp/{claim['mediaId']}.{extension}"
    output_path = f"/tmp/{claim['mediaId']}_compressed.{extension}"

    try:

        logger.info("Downloading original image from S3: object_key=%s",raw_object_key)
        download_image(
            bucket_name,
            raw_object_key,
            local_path
        )

        result = process_local_image(
            local_path,
            output_path,
            file_type,
            original_size
        )

        if result["action"] == "REJECT":
            logger.warning("Image rejected by content moderation: media_id=%s, ""nsfw_score=%.3f", claim["mediaId"],result["nsfw_score"])

            backend.fail({
                "rawObjectKey": raw_object_key,
                "attemptToken": attempt_token,
                "reason": "MODERATION_REJECTED",
                "nsfwScore": result["nsfw_score"]
            })

            return {
                "status": "REJECTED",
                "raw_object_key": raw_object_key
            }

        compressed_object_key = (
            f"processed/{claim['mediaId']}.{extension}"
        )

        logger.info("Uploading compressed image to S3: object_key=%s",compressed_object_key)

        upload_image(
            bucket_name,
            compressed_object_key,
            output_path,
            file_type
        )

        backend.complete({
            "rawObjectKey": raw_object_key,
            "compressedObjectKey": compressed_object_key,
            "originalSizeBytes": original_size,
            "compressedSizeBytes": result["compressed_size_bytes"],
            "attemptToken": attempt_token,
            "nsfwScore": result["nsfw_score"]
        })

        logger.info("Backend finalization completed: media_id=%s, ""original_size=%s, compressed_size=%s",claim["mediaId"],original_size, result["compressed_size_bytes"])

        return {
            "status": "COMPLETED",
            "raw_object_key": raw_object_key,
            "compressed_object_key": compressed_object_key,
            "compressed_size_bytes": result["compressed_size_bytes"]
        }

    finally:
        for path in (local_path, output_path):
            if os.path.exists(path):
                os.remove(path)
                logger.debug("Temporary file removed: path=%s",path)
