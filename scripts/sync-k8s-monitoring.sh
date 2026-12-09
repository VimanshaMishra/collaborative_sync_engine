#!/usr/bin/env bash
# Keep the Kubernetes Grafana provisioning copies in sync with the canonical
# files used by docker-compose. Run this after editing monitoring/.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
mkdir -p \
  "$root/k8s/grafana/provisioning/datasources" \
  "$root/k8s/grafana/provisioning/dashboards" \
  "$root/k8s/grafana/dashboards"

cp "$root/monitoring/grafana/provisioning/datasources/prometheus.yml" \
  "$root/k8s/grafana/provisioning/datasources/prometheus.yml"
cp "$root/monitoring/grafana/provisioning/dashboards/dashboards.yml" \
  "$root/k8s/grafana/provisioning/dashboards/dashboards.yml"
cp "$root/monitoring/grafana/dashboards/collab-dashboard.json" \
  "$root/k8s/grafana/dashboards/collab-dashboard.json"

echo "Synced Grafana provisioning files from monitoring/ to k8s/grafana/."
