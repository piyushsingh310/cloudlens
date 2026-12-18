import json

from processor import process_image

def lambda_handler(event, context):
    for record in event["Records"]:
        s3_event = json.loads(record["body"])