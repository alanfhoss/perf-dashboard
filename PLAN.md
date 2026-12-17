# Plan: Kubernetes performance dashboard (perf-dashboard)

## Context
The user (a former Java architect learning Claude Code) wants a "single pane of glass" for performance analysis of one namespace:
- Ingress/Gateway request rates
- Per-microservice request rates (plus errors and latency)
- Node CPU and memory

Looks don't matter yet: the goal is to integrate the metrics in one place. Decisions made:
- **Metrics:** kube-prometheus-stack, which the backend queries with PromQL
- **Service rates:** Istio service mesh, with the Istio ingress gateway driven by Gateway API
- **Backend:** Spring Boot 3, Java
- **Frontend:** React + Vite
- **Cluster:** 3-node kubeadm cluster on CRI-O (images built with podman, no Docker): two Vagrant VMs on the Windows laptop (one is the control plane) plus a bare-metal node on the Fedora machine. The control-plane node hosts an image registry at `192.168.1.110:5000`. It serves **HTTPS** with a lab CA (checked 2026-12-17; the earlier "plain HTTP" assumption was wrong), and all nodes already pull from it.
- **Deployment:** dashboard runs in-cluster, deployed with kustomize
- **Location:** new folder `kubernetes-sample-apps/perf-dashboard/`

The test workload is `microservices-demo` (Online Boutique), which includes a load generator (`microservices-demo/src/loadgenerator/loadgenerator.yaml`).

## Where the work happens (decided 2026-12-17)
**All development, builds, tests and deployment happen on the control-plane VM.** Nothing is built on the Windows laptop. Reasons:
- One toolchain in one place.
- The registry is on `localhost` there.
- The backend's port-forward to Prometheus is local.
- Changes can be tested against the real cluster straight away.

Editing is done with VS Code Remote-SSH into the VM, and Claude Code runs there too.

Before starting:
- Give the control-plane VM 2–3 GB more RAM. Maven, Node/Vite and a running Spring Boot app use about 1.5–2 GB, and the API server and etcd shouldn't be starved.
- Install whatever is missing on the VM: JDK 21+, Maven 3.9, Node 20+, podman, kubectl, helm, istioctl.
- Get the code onto the VM. Commit `perf-dashboard/` and clone it there; that's preferred over a Vagrant synced folder, which is slow and awkward with `node_modules` and file watching.

## Ingress (decided 2026-12-17): Traefik and Istio side by side
- Traefik keeps serving the existing routes on `192.168.1.200` (`dashboard.controlplane`, `frontend.controlplane`). Nothing in it changes.
- Istio gets its own GatewayClass (`istio`) and Gateway `edge` in `istio-ingress`, on MetalLB address `192.168.1.201` (pool `lab-pool`, `192.168.1.200-220`).
- Only the load generator and the perf-dashboard go through the Istio gateway, so their traffic shows in the gateway metrics.
- Moving other routes to Istio is a later decision, one route at a time.

## Layout
```
perf-dashboard/
  PLAN.md            this plan (copy kept in the repo so it travels to the VM)
  README.md          setup + run steps
  platform/          cluster prerequisites (one-time)
    prometheus-values.yaml   kube-prometheus-stack Helm values (kubeadm control-plane monitors disabled)
    istio-monitors.yaml      PodMonitor (envoy sidecars) + ServiceMonitor (istiod)
    gateway.yaml             Gateway API Gateway (istio class, MetalLB LoadBalancer at 192.168.1.201) + HTTPRoute -> boutique frontend
  backend/           Spring Boot 3.5, Java 21 target, Maven
  frontend/          React + Vite + Recharts
  Containerfile      multi-stage: node build -> maven build (copies dist into static/) -> temurin 21 JRE
  deploy/            kustomize: Deployment, Service, HTTPRoute for the dashboard itself
```
The app ships as one image: Spring Boot serves the built React bundle as static content, so there's no CORS and only one Deployment.

## Phase 0: platform
1. `helm install kps prometheus-community/kube-prometheus-stack -n monitoring --create-namespace -f platform/prometheus-values.yaml`. This goes first because it installs the CRDs that `istio-monitors.yaml` needs.
2. Install the Gateway API CRDs (`standard-install.yaml`, at the version your Istio release's docs give), then run `istioctl install --set profile=minimal -y`.
3. `kubectl apply -f platform/istio-monitors.yaml`
4. Label `microservices-demo-dev` with `istio-injection=enabled`, run `rollout restart deployment`, and check that the pods show 2/2.
5. `kubectl apply -f platform/gateway.yaml`, then curl `192.168.1.201` with `Host: boutique.local` and expect 200.
6. Point the load generator at the gateway. Patch `FRONTEND_ADDR` to `edge-istio.istio-ingress.svc.cluster.local:80` in both its init container and its main container. The load generator is **not** in the kustomize base or overlays. It lives only in `src/loadgenerator/loadgenerator.yaml`, with a `<LOAD_GENERATOR_IMAGE>` placeholder that Tilt fills in, so where to patch it depends on how it's deployed. If the load generator stays stuck in `Init` after injection, it's because its init container runs before the sidecar. Fix it with an annotation.
7. Port-forward `svc/kube-prometheus-stack-prometheus`, then check that the queries below return data before writing any Java.

## Phase 1: backend (Spring Boot)
Package `com.example.perfdash`:
- `PrometheusProperties`: `@ConfigurationProperties("prometheus")` holding `url`, `gatewayWorkload` (default `edge-istio`) and `rateWindow` (default `1m`)
- `PrometheusClient`: `RestClient` calls to `/api/v1/query` and `/api/v1/query_range`, mapping the JSON into records (`Sample`, `Series`)
- `MetricsService`: PromQL templates for each panel, with the namespace injected after validation against `^[a-z0-9-]+$` so callers can't inject PromQL
- `DashboardController`:
  - `GET /api/namespaces`: from `count by (namespace) (kube_namespace_labels)`; no Kubernetes API or RBAC needed
  - `GET /api/overview?namespace=X&range=15m`: one payload containing the gateway, services and nodes sections, each with current values plus time series
- Records for the DTOs. Spring Boot Actuator health endpoints back the liveness and readiness probes.

PromQL (initial):
- Gateway RPS by route or service and status class:
  `sum by (destination_service_name, response_code) (rate(istio_requests_total{reporter="source", source_workload="<gatewayWorkload>"}[1m]))`
- Service RPS:
  `sum by (destination_workload) (rate(istio_requests_total{reporter="destination", destination_workload_namespace="X"}[1m]))`
- Service error %: the same query filtered on `response_code=~"5.."`, or on `grpc_response_status!="0"` for gRPC (Online Boutique is mostly gRPC), divided by the total
- Service p95 latency:
  `histogram_quantile(0.95, sum by (le, destination_workload) (rate(istio_request_duration_milliseconds_bucket{reporter="destination", destination_workload_namespace="X"}[1m])))`
- Node CPU %: `1 - avg by (instance) (rate(node_cpu_seconds_total{mode="idle"}[1m]))`
- Node memory %: `1 - node_memory_MemAvailable_bytes / node_memory_MemTotal_bytes`

Tests: `MockRestServiceServer` tests for parsing Prometheus responses and handling errors (for example Prometheus being down or returning empty results), a controller `@WebMvcTest`, and tests for namespace validation. All of them run with `mvn test` on the control-plane VM.

## Phase 2: frontend (React + Vite)
- Top bar: namespace dropdown, time-range selector (15m, 1h, 6h), auto-refresh every 15 seconds
- Three stacked panels:
  - **Gateway:** RPS line chart by service, plus the 2xx, 4xx and 5xx split
  - **Services:** table of workload, RPS, error %, p95 and a sparkline, sortable by column
  - **Nodes:** CPU % and memory % per node as line charts
- A `fetch('/api/overview')` hook. The Vite dev server proxies `/api` to `localhost:8080`, and the backend reaches Prometheus through `kubectl port-forward`. Everything runs on the VM; open the app in a browser through the VS Code Remote-SSH port forward.

## Phase 3: package and deploy
- `podman build -f Containerfile -t localhost:<port>/perf-dashboard:0.1 .` then `podman push localhost:<port>/perf-dashboard:0.1`. Podman treats `localhost` registries as insecure, so no TLS flag is needed.
- The nodes pull the image using the registry's cluster-reachable address (`<cp-host>:<port>`), which is what they already use. Still to confirm: that host:port.
- The `deploy/` kustomization sets `images:` to `<cp-host>:<port>/perf-dashboard:0.1` and `PROMETHEUS_URL=http://kube-prometheus-stack-prometheus.monitoring:9090`. It also adds an HTTPRoute that exposes the dashboard through the same Istio Gateway.

## Verification
1. `mvn test` in `backend/` passes on the VM.
2. With the boutique load generator running through the gateway, the Prometheus UI shows nonzero results for each PromQL query above.
3. Running in dev mode (backend plus Vite dev server, with a port-forward to Prometheus):
   - the dashboard shows gateway RPS
   - all boutique workloads appear in the services table with nonzero RPS
   - node CPU and memory roughly match `kubectl top nodes`
4. In-cluster: the dashboard loads through the Gateway URL, and scaling the load generator up visibly raises the rates within about 30 seconds.

## Open items
- Memory: Istio, kube-prometheus-stack and Online Boutique need about 8 GB in total, spread across the **schedulable** nodes. Check the control plane's taint with `kubectl describe node <cp> | grep Taints`. If it's tainted, those workloads all land on the second VM and the Fedora node. The extra 2–3 GB for the control plane (above) is for development tooling, not cluster workloads.
- Node names: check whether node-exporter's `instance` label is the node name or `IP:9100`. If it's the IP, join with `kube_node_info` or relabel so the panel shows node names.
- Networking across machines: confirm that a pod on the Fedora node can reach a pod on a laptop VM.
- The registry's host:port is `192.168.1.110:5000`. It serves HTTPS, so `podman push` needs the lab CA trusted (or `--tls-verify=false` for a lab-only push). The earlier note about insecure localhost registries doesn't apply to this address.
- How Boutique is actually deployed. The `kustomize/dev` overlay pulls `registry.digitalocean.com/microservices-demo/*:v1.0.0`, which is probably not reachable from this cluster, and those images don't include the local changes in commit 250fe82 (frontend, checkoutservice, paymentservice). To run those changes, build the images with podman, push them to the control-plane registry, and point the overlay's `images:` at them.
- Leave `GRPC_TLS_ENABLED` unset for Boutique (commit 250fe82 added it). Istio mTLS already encrypts service-to-service traffic. App-level TLS would hide gRPC from the sidecars, so `grpc_response_status` and per-request metrics would be lost.
