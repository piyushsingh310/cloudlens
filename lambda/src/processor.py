import os
import boto3

from backend_client import BackendClient, BackendHTTPError
from image_utils import load_image, blur_region, censor_image, compress_image
from moderation import detect_content, moderate_detections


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


def process_local_image(image_path, output_path, output_format):
    image = load_image(image_path)

    detections = detect_content(image_path)
    moderation = moderate_detections(detections)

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

    return {
        "action": moderation["action"],
        "nsfw_score": moderation["nsfw_score"],
        "compressed_size_bytes": compressed_size
    }


def process_image(raw_object_key):
    backend = BackendClient()

    try:
        claim = backend.claim(raw_object_key)

    except BackendHTTPError as error:
        if error.status_code == 409:
            raise

        elif error.status_code == 410:
            return {"status": "SKIPPED"}

        else:
            raise

    # Check whether the backend granted the claim.

    if not claim["claimed"]:
        outcome = claim["outcome"]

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

    # Extract information from the successful claim.

    attempt_token = claim["attemptToken"]
    file_type = claim["fileType"]
    original_size = claim["originalSizeBytes"]
    raw_object_key = claim["rawObjectKey"]

    # Check whether we need to recover an earlier processing attempt.

    if claim["finalizationPending"]:
        compressed_object_key = claim["compressedObjectKey"]
        compressed_size = claim["compressedSizeBytes"]

        backend.complete({
            "rawObjectKey": raw_object_key,
            "compressedObjectKey": compressed_object_key,
            "originalSizeBytes": original_size,
            "compressedSizeBytes": compressed_size
        })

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

    download_image(
        bucket_name,
        raw_object_key,
        local_path
    )

    output_path = f"/tmp/{claim['mediaId']}_compressed.{extension}"

    result = process_local_image(
        local_path,
        output_path,
        file_type
    )

    if result["action"] == "REJECT":
        backend.fail({
            "rawObjectKey": raw_object_key,
            "reason": "MODERATION_REJECTED",
            "nsfwScore": result["nsfw_score"]
        })

        return {
            "status": "REJECTED",
            "raw_object_key": raw_object_key
        }

    compressed_object_key = f"processed/{claim['mediaId']}.{extension}"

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
        "nsfwScore": result["nsfw_score"]
    })

    return {
        "status": "COMPLETED",
        "raw_object_key": raw_object_key,
        "compressed_object_key": compressed_object_key,
        "compressed_size_bytes": result["compressed_size_bytes"]
    }