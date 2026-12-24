import json
import os
import logging
import urllib.error
import urllib.request

logger = logging.getLogger(__name__)

class BackendHTTPError(Exception):
    def __init__(self, status_code, response):
        self.status_code = status_code
        self.response = response
        super().__init__(
            f"Backend returned HTTP {status_code}: {response}"
        )

class BackendConnectionError(Exception):
    pass

class BackendClient:
    def __init__(self):
        self.base_url = os.environ.get(
            "CLOUDLENS_BACKEND_BASE_URL", ""
        ).rstrip("/")

        self.secret = os.environ.get(
            "CLOUDLENS_INTERNAL_PROCESSOR_SECRET", ""
        )

        self.timeout = int(
            os.environ.get("BACKEND_TIMEOUT_SECONDS", "15")
        )

        if not self.base_url:
            raise ValueError(
                "CLOUDLENS_BACKEND_BASE_URL is not configured"
            )

        if not self.secret:
            raise ValueError(
                "CLOUDLENS_INTERNAL_PROCESSOR_SECRET is not configured"
            )

    def _post(self, endpoint, payload):
        url = f"{self.base_url}/api/internal/media/processing/{endpoint}"

        body = json.dumps(payload).encode("utf-8")

        request = urllib.request.Request(
            url,
            data=body,
            headers={
                "Content-Type": "application/json",
                "Accept": "application/json",
                "X-Internal-Secret": self.secret
            },
            method="POST"
        )

        try:
            with urllib.request.urlopen(
                request,
                timeout=self.timeout
            ) as response:
                logger.info("Backend request successful: endpoint=%s, status_code=%s",endpoint,response.status)
                response_body = response.read().decode("utf-8")

                if not response_body:
                    return {}

                try:
                    return json.loads(response_body)
                except json.JSONDecodeError as error:
                    raise BackendConnectionError(
                        "Backend returned an invalid JSON response"
                    ) from error

        except urllib.error.HTTPError as error:
            response_body = error.read().decode("utf-8")

            try:
                response_data = json.loads(response_body)
            except json.JSONDecodeError:
                response_data = {"message": response_body}

            raise BackendHTTPError(
                error.code,
                response_data
            ) from error

        except urllib.error.URLError as error:
            logger.error("Backend returned HTTP error: endpoint=%s, status_code=%s",endpoint,error.codes)
            raise BackendConnectionError(
                f"Could not reach CloudLens backend: {error.reason}"
            ) from error

    def claim(self, raw_object_key):
        return self._post(
            "claim",
            {
                "rawObjectKey": raw_object_key
            }
        )

    def complete(self, payload):
        return self._post("complete", payload)

    def fail(self, payload):
        return self._post("fail", payload)
