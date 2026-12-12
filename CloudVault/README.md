# CloudVault — Secure File Storage & Processing Platform

**Tech:** AWS, Golang (Gin)

## About
A production-style file upload and processing platform. Users upload files through a Golang (Gin) REST API, and files are stored securely in AWS S3 using pre-signed URLs.

## How it works
- **Upload:** Golang (Gin) REST API issues pre-signed S3 URLs for secure uploads.
- **Processing:** On upload, an AWS Lambda function automatically processes the file (virus scan metadata, image compression, text extraction).
- **Notifications:** Status updates are sent via SNS/SQS.
- **Data:** User and file data are stored in RDS PostgreSQL inside a private VPC.
- **Security:** Proper IAM roles and policies.
- **Monitoring:** CloudWatch.

## Highlights
- Secure, pre-signed URL based storage
- Event-driven file processing
- Private VPC with least-privilege IAM
