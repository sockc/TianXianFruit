#!/usr/bin/env bash
# Read-only source capture, no production DB calls, no environment/credential dumps.
set -euo pipefail
app_dir="${1:-/home/ubuntu/TianXian-Server_V1.0.1-Lucky}"
out="${2:-$PWD/tianxian-rc13-native-source.tar.gz}"
cd "$app_dir"
cid="$(docker compose ps -q backend)"
test -n "$cid"
image="$(docker inspect -f '{{.Image}}' "$cid")"
expected='sha256:a3a491de45ade1ed369b95735c8a605e084915d1b09de971381438ed204c558c'
if [[ "$image" != "$expected" ]]; then
  printf 'Unexpected running backend image: %s\n' "$image" >&2
  exit 1
fi
umask 077
tmp="$(mktemp "${out}.tmp.XXXXXX")"
trap 'rm -f "$tmp"' EXIT
docker exec -i "$cid" python - "$image" >"$tmp" <<'PY'
import hashlib, io, pathlib, sys, tarfile
root=pathlib.Path("/app/app")
files={root/"main.py"}
routers=root/"routers"
for glob in ("purchase*.py", "*business*.py", "*inventory*.py", "sync*.py"):
    files.update(routers.glob(glob))
# Include stock modules if mounted in a separate package. No .env or data files.
for folder in ("shared_inventory", "shared_inventory_rc3", "services"):
    path=root/folder
    if path.is_dir():
        files.update(p for p in path.rglob("*.py")
            if folder != "services" or any(x in p.name for x in ("purchase","business","inventory")))
if not (root/"main.py").is_file() or not any("purchase_collab_v82" in p.name for p in files):
    raise RuntimeError("Native source layout mismatch")
manifest=[]
with tarfile.open(fileobj=sys.stdout.buffer, mode="w|gz") as archive:
    for path in sorted(files):
        if not path.is_file() or path.is_symlink() or root.resolve() not in path.resolve().parents:
            raise RuntimeError("Unsafe or missing source path")
        name=str(path.relative_to(root)); data=path.read_bytes()
        item=tarfile.TarInfo("app/"+name);item.size=len(data);item.mode=0o600
        archive.addfile(item,io.BytesIO(data))
        manifest.append(hashlib.sha256(data).hexdigest()+"  app/"+name)
    for name,value in (("IMAGE.txt",sys.argv[1]+"\n"),("SHA256SUMS","\n".join(manifest)+"\n")):
        data=value.encode();item=tarfile.TarInfo(name);item.size=len(data);item.mode=0o600
        archive.addfile(item,io.BytesIO(data))
PY
test "$(docker inspect -f '{{.Image}}' "$cid")" = "$expected"
test "$(docker compose ps -q backend)" = "$cid"
tar -tzf "$tmp" >/dev/null
mv "$tmp" "$out"
printf 'Source only: %s\n' "$out"
