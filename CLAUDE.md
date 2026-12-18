# perf-dashboard: working notes for Claude

Read PLAN.md for the original design. This file records what was built and decided since, plus the gotchas that cost time. Where the two disagree, this file reflects the current state.

## What this is
A single-namespace performance dashboard for a kubeadm lab cluster. It shows gateway request rates, per-service RPS / errors / p95, and per-node CPU and memory. Everything comes from Prometheus (kube-prometheus-stack), and the test workload is Online Boutique (`microservices-demo-dev`).

## Where work happens
- All development, builds, tests and deployment run on the **control-plane VM** (`controlplane`, 192.168.1.110). Don't build on the Windows laptop.
- Editing is done over VS Code Remote-SSH, and Claude Code runs on the VM.
- The VM has JDK 21, Maven 3.8.7 (the plan said 3.9; it works), Node 24, npm 11, podman 4.9, helm, kubectl. `gh` is **not** installed and there is no GitHub token.

## Layout
```
Containerfile        multi-stage: node build -> maven package (bundle copied to static/) -> temurin 21 JRE
.containerignore     keeps node_modules, target, dist, deploy, platform out of the build context
backend/             Spring Boot 3.5.0, Java 21, Maven. Port 8080.
frontend/            React + Vite + Recharts. Dev server on 5173.
deploy/              kustomize: namespace perf-dashboard, Deployment, Service, HTTPRoute
platform/            cluster prerequisites: prometheus-values, istio-monitors, gateway, boutique cert,
                     vite-dev-route (dev-only Traefik route)
PLAN.md              original plan (phases 0-3, PromQL, open items)
```

## Architecture
- **Backend** (`com.example.perfdash`): `PrometheusClient` (RestClient to `/api/v1/query` and `query_range`), `MetricsService` (PromQL templates, namespace validated against `^[a-z0-9-]+$`), `DashboardController`. Endpoints: `GET /api/namespaces` and `GET /api/overview?namespace=&range=` (range defaults to 15m). Spring Boot serves the built React bundle as static content in the image, so there's one Deployment and no CORS.
- **Config** (`application.yaml`): `PROMETHEUS_URL` (default `http://localhost:9090`), `GATEWAY_WORKLOAD` (default `edge-istio`), `RATE_WINDOW` (default `1m`).
- **Frontend**: `useDashboardData.js` (namespace list once; overview every 15 s), `series.js` (groups and pivots the Timeseries records for Recharts), and three panels in `components/`. The Vite dev server proxies `/api` to `localhost:8080`.
- **Deploy**: the image is `192.168.1.110:5000/perf-dashboard:0.1`. The Deployment sets `PROMETHEUS_URL=http://kube-prometheus-stack-prometheus.monitoring:9090`. Its HTTPRoute attaches to the Istio gateway `edge` (istio-ingress, 192.168.1.201) for host `perf-dashboard.local`.

## Metrics: decisions and current queries
- **Gateway RPS** comes from `istio_requests_total` with `reporter="source"` and `source_workload=edge-istio`. The backend groups it by **`response_code` only**, so the panel shows 2xx/3xx/4xx/5xx and not per service. Splitting by service needs a backend change.
- **Service RPS** uses `reporter="destination"` grouped by `destination_workload`, filtered to the namespace.
- **Service error %** counts only HTTP `5..` responses. **Known gap:** Online Boutique is gRPC, so errors come back as HTTP 200 with a gRPC status, and most services show `—`. The fix is `grpc_response_status!="0"` in the query.
- **p95** is `histogram_quantile(0.95, …istio_request_duration_milliseconds_bucket…)`, in ms.
- **Node CPU / memory** are **percentages (0–100)**. Node-exporter's `instance` is `IP:9100`, so the backend maps IP to node name through `kube_node_info` (`internal_ip` → `node`). Series carry a `node` label, and the backend logs a warning when the mapping misses (commit `2642462`).
- **Not built yet:** sparklines, a "requested CPU %" panel (scheduler view versus actual usage), and per-service history.

## Cluster facts that matter for this project
- **Ingress:** Traefik `traefik-gateway` (traefik ns, 192.168.1.200) serves `frontend.controlplane`, `dashboard.controlplane`, and `vite.controlplane` (dev only). Istio `edge` (192.168.1.201) serves `boutique.local` and `perf-dashboard.local`. These hostnames need entries in the laptop's hosts file.
- **Registry:** `192.168.1.110:5000`, HTTPS with a lab CA. Podman trusts it through `/etc/containers/certs.d/192.168.1.110:5000/lab-ca.crt`, so no TLS flag is needed.
- **Controlplane scheduling:** tainted `NoSchedule`, and only 2 allocatable CPUs. System pods already request about 1.4 CPU. Pods must tolerate the taint and use affinity to land there.
- **node01** (192.168.1.111) is `NotReady`. Its VM hit a VirtualBox Guru Meditation after a host force-kill, and the VM hasn't been restarted yet. The host-side log (`VBox.log`) is needed to diagnose it.
- **Load generator:** `loadgenerator` in `microservices-demo-dev`, 4 replicas, with a 300m CPU request on `main` and an injected `istio-proxy`. Two pods went Pending because the controlplane's requested CPU is full. The user planned to try a 100m request (`kubectl set resources … -c main --requests=cpu=100m`). Check the outcome before assuming it worked.
- **Disk:** the root LV was extended from 31G to 62G. Container logs are already capped by the kubelet (5Mi × 3). Images in `/var/lib/containers` (~6 GB) are the main consumer. Pruning and a journal cap were deferred.

## Commands
```bash
# Backend (needs the Prometheus port-forward first)
kubectl -n monitoring port-forward svc/kube-prometheus-stack-prometheus 9090:9090
cd backend && mvn spring-boot:run          # not "sprint-boot"

# Tests (13 passing as of this commit)
cd backend && mvn test

# Frontend
cd frontend && npm run dev                 # http://localhost:5173
cd frontend && npm run build

# Image and deploy
podman build -f Containerfile -t 192.168.1.110:5000/perf-dashboard:0.1 .
podman push 192.168.1.110:5000/perf-dashboard:0.1
kubectl apply -k deploy
kubectl -n perf-dashboard rollout status deploy/perf-dashboard

# Git push over SSH (the default SSH config doesn't use this key)
GIT_SSH_COMMAND='ssh -i /home/vagrant/.ssh/id_github -o IdentitiesOnly=yes' git push
```

## Git
- `master` is the base. Merged branches: `feature/backend` (PR #3) and `feature/istio-gateway-metallb`.
- `feature/frontend` (commit `7d01604`) is pushed, with a PR open against `master`. Its test plan still has one open item: a browser check of the panels.
- Commit messages end with the `Co-Authored-By: Claude Haiku 5.5 <noreply@anthropic.com>` line. PR descriptions end with the "Generated with Claude Code" line.
- Pushes go to origin (`git@github.com:alanfhoss/perf-dashboard.git`). Confirm with the user before pushing or opening PRs.

## Open items
- Browser check of the three panels against live data.
- Dev access: the VS Code port forward on 5173 works. The Traefik route (`vite-dev-route.yaml`) is applied, and it needs the `vite.controlplane` hosts entry on the laptop.
- The `perf-dashboard.local` hosts entry on the laptop.
- The gRPC error-rate fix, per-service gateway RPS, and a requested-CPU panel.
- Verify the loadgenerator 100m change, and decide whether it belongs in the source manifest so Tilt doesn't revert it.
- Recover node01 once the host-side VirtualBox log is available.
- `vboxsf` warning in the guest: `Unknown parameter 'tag'`. The host's Guest Additions is newer than the guest's. Update the guest additions to match.
- Image pruning and a journal size cap, when the user is ready.
