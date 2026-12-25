import json
import logging
import os
from urllib.parse import unquote_plus
from .processor import process_image

logging.getLogger().setLevel(
    os.environ.get("LOG_LEVEL", "INFO").upper()
)

logger = logging.getLogger(__name__)

def lambda_handler(event, context):
    records = event.get("Records")

    if not isinstance(records, list):
        raise ValueError("Invalid SQS event: Records must be a list")

    batch_item_failures = []

    for record in records:
        if not isinstance(record, dict):
            raise ValueError("Invalid SQS record")

        message_id = record.get("messageId")

        if not isinstance(message_id, str) or not message_id:
            raise ValueError("SQS record is missing messageId")

        try:
            body = record.get("body")

            if not isinstance(body, str):
                raise ValueError("SQS message body is missing or invalid")

            s3_event = json.loads(body)

            if not isinstance(s3_event, dict):
                raise ValueError("Invalid S3 event payload")

            if s3_event.get("Event") == "s3:TestEvent":
                logger.info("Received S3 test event; skipping.")
                continue

            s3_records = s3_event.get("Records")

            if not isinstance(s3_records, list) or not s3_records:
                raise ValueError("S3 event contains no valid Records")

            for s3_record in s3_records:
                if not isinstance(s3_record, dict):
                    raise ValueError("Invalid S3 event record")

                if s3_record.get("eventSource") != "aws:s3":
                    raise ValueError("Unexpected S3 event source")

                event_name = s3_record.get("eventName", "")

                if not event_name.startswith("ObjectCreated:"):
                    continue

                s3_data = s3_record.get("s3")

                if not isinstance(s3_data, dict):
                    raise ValueError("Missing S3 event information")

                object_data = s3_data.get("object")

                if not isinstance(object_data, dict):
                    raise ValueError("Missing S3 object information")

                encoded_key = object_data.get("key")

                if not isinstance(encoded_key, str) or not encoded_key:
                    raise ValueError("Missing S3 object key")

                raw_object_key = unquote_plus(encoded_key)

                if not raw_object_key.startswith("raw/"):
                    logger.info("Skipping non-raw S3 object: object_key=%s",raw_object_key)
                    continue

                print(f"Processing uploaded object: {raw_object_key}")
                logger.info("Starting image processing: object_key=%s",raw_object_key)
                
                process_image(raw_object_key)
                
                logger.info("Image processing finished: object_key=%s",raw_object_key)

        except Exception as error:
            logger.exception("Failed to process SQS message: message_id=%s",record.get("messageId", "unknown"))

            batch_item_failures.append({
                "itemIdentifier": message_id
            })

    return {
        "batchItemFailures": batch_item_failures
    }