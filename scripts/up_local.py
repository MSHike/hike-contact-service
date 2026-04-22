#!/usr/bin/env python3
"""
Start local infra (MySQL, Redis, optionally Kafka) for hike-contact-service.

Uses the module's docker-compose.yml. Kafka is intentionally skipped — it's
optional for most endpoints and adds ~30s to startup. If you need it, pass
--with-kafka.

Prerequisites:
    - Docker Desktop running
    - docker compose plugin (bundled with Docker Desktop)

Usage (run from the hike-contact-service module root):
    python3 scripts/up_local.py                 # start mysql + redis
    python3 scripts/up_local.py --with-kafka    # also start kafka + zookeeper
    python3 scripts/up_local.py --down          # stop everything
    python3 scripts/up_local.py --wipe          # stop + delete all data volumes
"""
import argparse
import socket
import subprocess
import sys
import time
from pathlib import Path

# scripts/ lives directly under the hike-contact-service module root, so the
# parent of this file's directory is the module root where docker-compose.yml lives.
MODULE_ROOT = Path(__file__).resolve().parent.parent
COMPOSE_DIR = MODULE_ROOT
COMPOSE_FILE = COMPOSE_DIR / "docker-compose.yml"

# Services → (container name, host port for probe)
# Single MySQL hosts both hike_master and hike_tenant_local databases.
CORE = {
    "mysql-master": ("hike-mysql-master", 3306),
    "redis":        ("hike-redis",        6379),
}
KAFKA = {
    "zookeeper": ("hike-zookeeper", None),
    "kafka":     ("hike-kafka",     9092),
}

HEALTH_TIMEOUT_SEC = 120

# ANSI colors
G = "\033[32m"; R = "\033[31m"; Y = "\033[33m"; B = "\033[34m"; D = "\033[2m"; N = "\033[0m"


def run(cmd, check=True, cwd=None, capture=False):
    """Run a subprocess command, printing it first."""
    print(f"{D}$ {' '.join(cmd)}{N}")
    return subprocess.run(
        cmd, check=check, cwd=cwd,
        capture_output=capture, text=True,
    )


def check_prereqs():
    if not COMPOSE_FILE.exists():
        sys.exit(f"{R}✗ Expected compose file at {COMPOSE_FILE}{N}")
    try:
        run(["docker", "info"], capture=True)
    except (FileNotFoundError, subprocess.CalledProcessError):
        sys.exit(
            f"{R}✗ Docker is not running or not installed.\n"
            f"  Install Docker Desktop from https://www.docker.com/products/docker-desktop\n"
            f"  and make sure it's running.{N}"
        )
    try:
        run(["docker", "compose", "version"], capture=True)
    except subprocess.CalledProcessError:
        sys.exit(f"{R}✗ 'docker compose' plugin not found. Update Docker Desktop.{N}")


def start(services):
    print(f"\n{Y}▶ Starting {', '.join(services)}…{N}")
    run(["docker", "compose", "up", "-d", *services], cwd=str(COMPOSE_DIR))


def stop(wipe=False):
    print(f"\n{Y}▶ Stopping services{'  (+ wiping data volumes)' if wipe else ''}…{N}")
    cmd = ["docker", "compose", "down"]
    if wipe:
        cmd.append("-v")
    run(cmd, cwd=str(COMPOSE_DIR))
    print(f"{G}✓ Stopped.{N}")


def wait_healthy(service, container, timeout=HEALTH_TIMEOUT_SEC):
    """Poll docker inspect until the container reports healthy."""
    print(f"  {service:<14} ", end="", flush=True)
    start_t = time.time()
    last = ""
    while time.time() - start_t < timeout:
        res = subprocess.run(
            ["docker", "inspect", "-f", "{{.State.Health.Status}}", container],
            capture_output=True, text=True,
        )
        status = res.stdout.strip() if res.returncode == 0 else "missing"
        # containers without a healthcheck (e.g. zookeeper) show "" — treat running as OK
        if status == "healthy" or status == "":
            # double-check container is actually running if no healthcheck
            running = subprocess.run(
                ["docker", "inspect", "-f", "{{.State.Running}}", container],
                capture_output=True, text=True,
            ).stdout.strip()
            if running == "true":
                print(f"{G}healthy{N}  ({int(time.time() - start_t)}s)")
                return True
        if status != last:
            last = status
            print(f"{D}[{status or 'starting'}]{N} ", end="", flush=True)
        time.sleep(2)
    print(f"{R}TIMEOUT{N}")
    return False


def port_open(host, port):
    try:
        with socket.create_connection((host, port), timeout=2):
            return True
    except OSError:
        return False


def verify_ports(services):
    print(f"\n{Y}▶ Verifying reachable ports…{N}")
    all_ok = True
    for name, (_container, port) in services.items():
        if port is None:
            continue
        ok = port_open("localhost", port)
        mark = f"{G}OPEN{N}" if ok else f"{R}CLOSED{N}"
        print(f"  localhost:{port:<6} {name:<14} {mark}")
        all_ok = all_ok and ok
    return all_ok


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--with-kafka", action="store_true", help="also start zookeeper + kafka")
    ap.add_argument("--down", action="store_true", help="stop all services")
    ap.add_argument("--wipe", action="store_true", help="stop + delete all named volumes (destroys data)")
    args = ap.parse_args()

    check_prereqs()

    if args.down or args.wipe:
        stop(wipe=args.wipe)
        return

    services = dict(CORE)
    if args.with_kafka:
        services.update(KAFKA)

    start(list(services.keys()))

    print(f"\n{Y}▶ Waiting for healthchecks…{N}")
    all_healthy = True
    for name, (container, _port) in services.items():
        if not wait_healthy(name, container):
            all_healthy = False

    if not all_healthy:
        print(f"\n{R}✗ One or more services failed to become healthy.{N}")
        print(f"  Inspect logs with: {D}docker compose logs{N}")
        sys.exit(1)

    if not verify_ports(services):
        print(f"\n{R}✗ Some ports are not reachable.{N}")
        sys.exit(1)

    print(f"\n{G}✓ Local infra is up.{N}")
    print(f"""
{B}Next step — run the service (from the hike-contact-service module root):{N}

  export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
  mvn spring-boot:run

{B}Then smoke-test the APIs:{N}

  python3 scripts/test_apis.py

{B}Stop infra later:{N}

  python3 scripts/up_local.py --down
  python3 scripts/up_local.py --wipe    {D}# also deletes MySQL / Redis data volumes{N}
""")


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit(f"\n{R}Interrupted.{N}")
