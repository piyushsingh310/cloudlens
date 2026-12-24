import json
import unittest
from unittest.mock import patch

from src.handler import lambda_handler

def create_sqs_record(message_id, s3_records=None, body=None):
    if body is None:
        body = json.dumps({
            "Records": s3_records or []
        })

    return {
        "messageId": message_id,
        "body": body
    }

def create_s3_record(key, event_name="ObjectCreated:Put"):
    return {
        "eventSource": "aws:s3",
        "eventName": event_name,
        "s3": {
            "bucket": {
                "name": "cloudlens-bucket"
            },
            "object": {
                "key": key
            }
        }
    }

class TestLambdaHandler(unittest.TestCase):

    @patch("src.handler.process_image")
    def test_raw_upload_is_processed(self, mock_process):
        record = create_sqs_record(
            "message-1",
            [create_s3_record("raw/image.jpg")]
        )

        result = lambda_handler({"Records": [record]}, None)

        mock_process.assert_called_once_with("raw/image.jpg")
        self.assertEqual(result, {"batchItemFailures": []})

    @patch("src.handler.process_image")
    def test_non_raw_object_is_skipped(self, mock_process):
        record = create_sqs_record(
            "message-1",
            [create_s3_record("processed/image.jpg")]
        )

        result = lambda_handler({"Records": [record]}, None)

        mock_process.assert_not_called()
        self.assertEqual(result, {"batchItemFailures": []})

    @patch("src.handler.process_image")
    def test_s3_test_event_is_ignored(self, mock_process):
        record = create_sqs_record(
            "message-1",
            body=json.dumps({"Event": "s3:TestEvent"})
        )

        result = lambda_handler({"Records": [record]}, None)

        mock_process.assert_not_called()
        self.assertEqual(result, {"batchItemFailures": []})

    @patch("src.handler.process_image")
    def test_processing_failure_is_reported(self, mock_process):
        mock_process.side_effect = RuntimeError("Processing failed")

        record = create_sqs_record(
            "message-1",
            [create_s3_record("raw/image.jpg")]
        )

        result = lambda_handler({"Records": [record]}, None)

        self.assertEqual(
            result,
            {
                "batchItemFailures": [
                    {"itemIdentifier": "message-1"}
                ]
            }
        )

    @patch("src.handler.process_image")
    def test_messages_are_handled_independently(self, mock_process):
        mock_process.side_effect = [
            None,
            RuntimeError("Processing failed")
        ]

        records = [
            create_sqs_record(
                "message-1",
                [create_s3_record("raw/first.jpg")]
            ),
            create_sqs_record(
                "message-2",
                [create_s3_record("raw/second.jpg")]
            )
        ]

        result = lambda_handler({"Records": records}, None)

        self.assertEqual(
            result,
            {
                "batchItemFailures": [
                    {"itemIdentifier": "message-2"}
                ]
            }
        )

        self.assertEqual(mock_process.call_count, 2)

if __name__ == "__main__":
    unittest.main()