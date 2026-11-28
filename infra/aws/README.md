# AWS Single-EC2 Deployment Package

This directory contains the Terraform IaC, ECR build/push workflow, Caddy HTTPS configuration, and AWS-specific Docker Compose stack for deploying the full 6-service platform onto a single Amazon EC2 instance (`t3.xlarge`, 4 vCPU / 16 GiB RAM default).

> **Single-Instance Architecture Disclosure**: This initial cloud deployment runs all six microservices, PostgreSQL 17, Redis 7, Kafka 4.4, and observability on one EC2 instance. It is **not highly available** and represents a **single point of failure**.

See [`docs/AWS-DEPLOYMENT.md`](../../docs/AWS-DEPLOYMENT.md) for complete setup, secret population, SSM port-forwarding for Grafana, cost estimates, troubleshooting, and teardown instructions.
