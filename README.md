# CloudLens

A full-stack media hosting and delivery platform built around direct-to-cloud uploads, automated image optimization, and content moderation.
Partners upload raw images directly to Amazon S3, an event-driven Python worker moderates and compresses them asynchronously, and customers browse public or link-shared private galleries through authorized, expiring download links.

Visit Project : https://cloudlens-8e5.pages.dev/

[Features](#features) · [Architecture](#architectural-overview) · [Engineering Highlights](#engineering-highlights) · [Tech Stack](#tech-stack) · [Project Structure](#project-structure) · [Local Setup](#getting-started-for-local-development)

---

## Features

**To Upload Images**
- Drag-and-drop image uploads (`JPEG`, `PNG`, `WebP`, up to 10 MiB) with live upload progress and automatic status polling while assets are processed in the background.
- Upload dashboard showing total, pending, processed, and failed counts alongside upload volume and global storage usage.
- Gallery management with `PUBLIC` and `PRIVATE` visibility, media assignment/removal, and one-click share link regeneration if old link is compromised.

**To View Images**
- Browse public partner galleries on `/explore`, or paste a private share link or token to open restricted galleries.
- Authorized image downloads via short-lived S3 presigned URLs.
- Personal `/saved` collection to bookmark and revisit images across public and shared private galleries.
- Interactive `/demo` mode with a live `Partner` / `Customer` role switcher running on isolated mock data—no signup required.
- Email/password authentication with 6-digit OTP signup verification, plus Google SignIn.

---

## Architectural Overview

### 1. System Architecture : Application and Cloud Infrastructure

<img width="850" height="600" alt="image" src="https://github.com/user-attachments/assets/2382ae84-1e09-4ad8-84ce-782cee20f24e" />

### 2. Processing Pipeline : Asynchronous Processing and Reliability

This diagram illustrates the image processing lifecycle, including message consumption, processing ownership, lease-based execution, idempotent operations, failure handling, and backend status finalization.

```mermaid
sequenceDiagram
    participant C as React Client
    participant A as Spring Boot API
    participant S3 as Amazon S3
    participant Q as SQS / Lambda

    C->>A: POST /api/media/request-upload
    A-->>C: Presigned PUT URL + quota reservation
    C->>S3: PUT raw/{id}.{ext} (If-None-Match: *)
    C->>A: POST /api/media/{id}/confirm
    S3-->>Q: ObjectCreated event
    Q->>A: POST /api/internal/media/processing/claim
    A-->>Q: attemptToken + 360s lease
    Q->>S3: Download raw, moderate & compress
    Q->>S3: Upload processed/{id}.{ext}
    Q->>A: POST /api/internal/media/processing/complete
    A->>S3: Verify processed object size & delete raw
    A-->>Q: Mark COMPLETED & reconcile quota
```
---

## Technical Implementation

### 1. Direct-to-S3 Image Uploads

- Uses pre-signed S3 URLs to upload images directly from the browser, avoiding image data passing through the Spring Boot backend.
- Validates file type, size and file signatures before authorising uploads.
- Uses conditional S3 uploads to prevent overwriting existing objects and verifies uploaded objects before confirming them in the backend.

### 2. Asynchronous Image Processing

- Uses an S3 → SQS → AWS Lambda workflow to process uploaded images independently of the upload request.
- Tracks processing ownership using time-limited leases and unique attempt tokens to help prevent duplicate or conflicting processing.
- Handles failed messages through SQS retries and a Dead-Letter Queue, with recovery support for interrupted processing.

### 3. Image Moderation and Compression

- Integrates NudeNet with ONNX Runtime to detect specified sensitive image content and determine whether an image should be accepted, blurred or rejected.
- Applies targeted blurring to detected regions and normalizes image orientation before processing.
- Compresses supported image formats and retains the original when the compressed output is larger.

### 4. Storage Quotas and Cleanup

- Implements database-backed storage reservations to prevent uploads from exceeding the configured storage quota.
- Adjusts reserved storage based on the resulting processed image size.
- Uses scheduled cleanup with retry tracking to handle abandoned uploads and remove eligible deleted or rejected image assets.

### 5. Authentication and Access Control

- Generates random private-gallery access tokens and stores their hashes rather than the original tokens.
- Implements email OTP authentication with expiry, resend cooldowns, attempt limits and database-backed rate limiting.
- Uses JWT authentication and role-based access control to protect backend operations and user-specific resources.

---

## Tech Stack

| Layer | Technologies |
|---|---|
| **Frontend** | React 19, JavaScript, Vite 8, React Router 7 |
| **Backend** | Java 17, Spring Boot 4.1, Spring Security, Spring Data JPA, Spring Mail, JWT (jjwt), AWS SDK for Java |
| **Database & Storage** | PostgreSQL 17 (Local), Prisma Postgres (Deployment), Amazon S3 (cloud Image storage) |
| **Image Processing & AI** | Python, Pillow, NumPy, NudeNet, ONNX Runtime |
| **Cloud Infrastructure** | AWS Lambda, Amazon SQS, Amazon CloudWatch (Monitoring), Google Cloud Run (Backend Deployment), Cloudflare Pages (Frontend Deployment) |
| **Authentication & Communication** | JWT, Google Sign-In, Brevo (OTP service) |
| **Development & Tooling** | Docker, Maven, boto3 |

---

## Project Structure

```text
CloudLens/
├── backend/                          # Spring Boot REST API
│   ├── Dockerfile                    # Multi-stage Java 17 build
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/cloudlens/backend/
│       │   ├── config/               # AWS S3 client & scheduling setup
│       │   ├── controller/           # Auth, gallery, upload, partner, saved, internal endpoints
│       │   ├── dto/                  # Request/response records & payloads
│       │   ├── entity/               # JPA entities (User, Gallery, MediaUpload, OTP, Quota)
│       │   ├── enums/                # Role, UploadStatus, ReservationStatus, Visibility
│       │   ├── exception/            # Domain exceptions & global handler
│       │   ├── repository/           # Spring Data JPA repositories
│       │   ├── security/             # JWT filter, internal secret filter, CORS, IP resolver
│       │   └── service/              # Quota, cleanup, processing, OTP, S3 key normalizer
│       ├── main/resources/
│       │   ├── application.properties
│       │   ├── application-local.properties.example
│       │   └── db/                   # SQL migrations (OTP challenges, legacy storage)
│       └── test/                     # Unit & integration test suite
├── frontend/                         # React + Vite SPA
│   ├── package.json
│   └── src/
│       ├── components/               # Common UI, landing sections, lightbox, dropzone
│       ├── context/                  # AuthContext & ThemeContext
│       ├── demo/                     # Isolated /demo environment with mock data
│       ├── layouts/                  # MainLayout
│       ├── pages/
│       │   ├── auth/                 # Login & OTP-verified Signup
│       │   ├── customer/             # Explore, Gallery View, Saved
│       │   └── partner/              # Dashboard, Upload, History, Galleries
│       ├── services/                 # API client wrapper
│       └── utils/                    # Client file validation & magic-byte reader
├── lambda/                           # SQS-triggered Python image worker
│   ├── requirements.txt
│   ├── src/
│   │   ├── handler.py                # SQS event parser & partial batch failures
│   │   ├── processor.py              # Claim -> moderate -> compress -> upload -> complete
│   │   ├── moderation.py             # NudeNet detection & ALLOW/BLUR/REJECT rules
│   │   ├── image_utils.py            # EXIF fix, Gaussian blur, compression
│   │   └── backend_client.py         # Authenticated callbacks to Spring Boot
│   └── test_*.py                     # Worker unit tests
├── devops/
│   ├── .env.example
│   └── docker-compose.yml            # Local PostgreSQL 17 service
└── .env.example                      # Root environment template
```

*(Pre-built Lambda packaging artifacts under `lambda/` are omitted from the tree above.)*

---

## Getting Started for Local Development

### Prerequisites
- **Java 17** (Maven wrapper `./mvnw` / `mvnw.cmd` is included)
- **Node.js** (18+ recommended) and `npm`
- **Docker** (for running PostgreSQL locally)
- **AWS S3 bucket** with IAM credentials (required for uploads and downloads)
- **Optional:** Google OAuth Client ID (for Google Sign-In) and SMTP credentials (for signup OTP emails)

### 1. Clone the repository

```bash
git clone <your-repo-url>
cd CloudLens
```
### 2. Start PostgreSQL with Docker

```bash
cp devops/.env.example devops/.env
# Edit devops/.env and set POSTGRES_PASSWORD
docker compose -f devops/docker-compose.yml --env-file devops/.env up -d
```
This starts PostgreSQL 17 on `localhost:5432` with database `cloudlens_db` and user `cloudlens_user`.

### 3. Configure and run the backend

Copy the local properties template:

```bash
cp backend/src/main/resources/application-local.properties.example backend/src/main/resources/application-local.properties
```
Fill in your credentials in `backend/src/main/resources/application-local.properties`. Because the default `application.properties` points to a hosted Prisma Postgres URL, add these overrides when using the local Docker container:

```properties
spring.datasource.url=jdbc:postgresql://localhost:5432/cloudlens_db
spring.datasource.username=cloudlens_user
spring.datasource.password=<same password as devops/.env>
aws.s3.bucket-name=<your-s3-bucket-name>
aws.region=<your-aws-region>
```

You also need 32+ byte (256-bit) secrets for `jwt.secret`, `cloudlens.otp.hash-secret`, and `cloudlens.rate-limit.hash-secret`, plus a value for `cloudlens.internal.processor-secret` if running the Lambda worker against your API.

Start the API:

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
# On Windows PowerShell:
# .\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local"
```
The backend runs on `http://localhost:8080`.

### 4. Configure and run the frontend

```bash
cd frontend
cp .env.example .env
# Set VITE_API_BASE_URL=http://localhost:8080 (and optional VITE_GOOGLE_CLIENT_ID)
npm install
npm run dev
```
The app will be available at `http://localhost:5173`.

### 5. Lambda worker (optional, for automated processing)

In production, S3 `ObjectCreated` events under `raw/` trigger an SQS queue wired to `lambda/src/handler.py:lambda_handler` with these environment variables:

| Variable | Purpose |
| --- | --- |
| `CLOUDLENS_S3_BUCKET` | Target S3 bucket name |
| `CLOUDLENS_BACKEND_BASE_URL` | Public base URL of the Spring Boot API |
| `CLOUDLENS_INTERNAL_PROCESSOR_SECRET` | Must match `INTERNAL_PROCESSOR_SECRET` on the backend |
| `BACKEND_TIMEOUT_SECONDS` | Optional HTTP timeout (default: `15`) |
| `LOG_LEVEL` | Optional log level (default: `INFO`) |

To install dependencies locally and run the worker tests (`boto3` is preinstalled in AWS Lambda, and `nudenet` is loaded dynamically for live inference):

```bash
cd lambda
pip install -r requirements.txt boto3
python -m unittest discover -p "test_*.py"
```

### Running Tests & Checks

```bash
# Backend unit & integration tests
cd backend && ./mvnw test
# Frontend lint & production build
cd frontend && npm run lint && npm run build
# Lambda worker unit tests
cd lambda && python -m unittest discover -p "test_*.py"
```
