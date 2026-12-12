# K8s GitOps Pipeline — Self-Healing Microservice Deployment

**Tech:** Kubernetes (EKS), GitHub Actions, ArgoCD, Docker, Prometheus, Grafana

## About
An end-to-end GitOps CI/CD pipeline that deploys a self-healing microservice.

## How it works
- **CI:** GitHub Actions builds, tests and pushes Docker images.
- **CD:** ArgoCD automatically syncs Kubernetes manifests when code is merged.
- **Runtime:** Kubernetes (EKS) with Horizontal Pod Autoscaling, liveness/readiness probes and rolling updates (zero downtime).
- **Observability:** Prometheus + Grafana dashboards for CPU, memory, pod health and custom metrics.
