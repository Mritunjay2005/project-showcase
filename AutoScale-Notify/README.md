# AutoScale Notify — Serverless Cost & Infra Alert System

**Tech:** AWS (Serverless), CloudFormation

## About
A fully serverless monitoring and alerting system for infrastructure events and cost anomalies.

## How it works
- Watches EC2 Auto Scaling events and cost anomalies via CloudWatch Alarms and AWS Budgets.
- When a threshold is breached, a Lambda function runs.
- Lambda fetches relevant resource tags from RDS.
- Formatted alerts are sent via SNS (email/SMS).

## Highlights
- Entire infrastructure defined as code with AWS CloudFormation
- No servers to manage
