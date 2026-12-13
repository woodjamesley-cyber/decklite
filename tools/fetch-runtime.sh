#!/usr/bin/env bash
# Fetches the PRoot binaries that Android must execute from the native library directory.
#
# Android 10+ (targetSdk 29+) blocks execution of files that the app writes into its own
# data directory. Executables shipped in the APK under lib/<abi>/ are extracted by the
# package manager into an executable directory, so PRoot and its two shared libraries are
# placed in app/src/main/jniLibs/arm64-v8a before the Gradle build.
#
# Every download is checked against the pinned SHA-256 below. The binaries themselves are
# not stored in git.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/app/src/main/jniLibs/arm64-v8a"
WORK="$ROOT/build/runtime-fetch"

PROOT_DEB="proot_5.1.107.105_aarch64.deb"
PROOT_SHA="da329490a50b9708d3be17357013cb3cd1c20b84c1849b51d437cb19ea2b1439"
TALLOC_DEB="libtalloc_2.5.0_aarch64.deb"
TALLOC_SHA="556591f43bb773ad8777e1a29522640866a55f95dab71914418b94a8c58ad5a7"
SHMEM_DEB="libandroid-shmem_0.7_aarch64.deb"
SHMEM_SHA="0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6"

POOL="https://packages.termux.dev/apt/termux-main/pool/main"

mkdir -p "$OUT" "$WORK"

fetch() {
  local url="$1" sha="$2" file="$WORK/$3"
  if [[ -f "$file" ]] && echo "$sha  $file" | sha256sum -c --status; then
    echo "cached  $(basename "$file")"
    return
  fi
  echo "fetch   $url"
  curl -fL --retry 3 --retry-delay 2 --connect-timeout 20 -o "$file" "$url"
  echo "$sha  $file" | sha256sum -c --status
}

fetch "$POOL/p/proot/$PROOT_DEB" "$PROOT_SHA" "$PROOT_DEB"
fetch "$POOL/libt/libtalloc/$TALLOC_DEB" "$TALLOC_SHA" "$TALLOC_DEB"
fetch "$POOL/liba/libandroid-shmem/$SHMEM_DEB" "$SHMEM_SHA" "$SHMEM_DEB"

python3 - "$WORK" "$OUT" "$PROOT_DEB" "$TALLOC_DEB" "$SHMEM_DEB" <<'PY'
import io, lzma, os, sys, tarfile

work, out, proot_deb, talloc_deb, shmem_deb = sys.argv[1:6]

def ar_members(path):
    """Yields (name, bytes) for a Debian binary package (ar format)."""
    with open(path, 'rb') as handle:
        if handle.read(8) != b'!<arch>\n':
            raise SystemExit(f'{path}: not an ar archive')
        while True:
            header = handle.read(60)
            if len(header) < 60:
                return
            name = header[0:16].decode().strip()
            size = int(header[48:58].decode().strip())
            data = handle.read(size)
            if size % 2:
                handle.read(1)
            yield name, data

def deb_tar(path):
    for name, data in ar_members(path):
        if name.startswith('data.tar'):
            if name.endswith('.xz'):
                data = lzma.decompress(data)
            elif name.endswith('.gz'):
                import gzip
                data = gzip.decompress(data)
            return tarfile.open(fileobj=io.BytesIO(data))
    raise SystemExit(f'{path}: no data.tar member')

def extract(deb, member_suffix):
    with deb_tar(deb) as tar:
        for member in tar.getmembers():
            if member.isfile() and member.name.endswith(member_suffix):
                return tar.extractfile(member).read()
    raise SystemExit(f'{deb}: missing {member_suffix}')

def patch_needed(image, old, new):
    """Rewrites a DT_NEEDED string in place, padded with NUL bytes so offsets stay valid."""
    if len(new) > len(old):
        raise SystemExit('patch_needed: replacement must not be longer than the original')
    needle = old.encode() + b'\0'
    replacement = new.encode() + b'\0' * (len(old) - len(new) + 1)
    if image.count(needle) != 1:
        raise SystemExit(f'patch_needed: expected one "{old}" entry')
    return image.replace(needle, replacement)

proot = extract(os.path.join(work, proot_deb), 'usr/bin/proot')
# Termux only extracts files that match lib*.so, so libtalloc.so.2 must be renamed in the
# dependency table. The soname of the shipped library is changed to match.
proot = patch_needed(proot, 'libtalloc.so.2', 'libtalloc.so')
loader = extract(os.path.join(work, proot_deb), 'libexec/proot/loader')
talloc = extract(os.path.join(work, talloc_deb), 'usr/lib/libtalloc.so.2.5.0')
shmem = extract(os.path.join(work, shmem_deb), 'usr/lib/libandroid-shmem.so')

for name, data, mode in (
    ('libproot.so', proot, 0o755),
    ('libproot_loader.so', loader, 0o755),
    ('libtalloc.so', talloc, 0o755),
    ('libandroid-shmem.so', shmem, 0o755),
):
    target = os.path.join(out, name)
    with open(target, 'wb') as handle:
        handle.write(data)
    os.chmod(target, mode)
    print(f'wrote   {name} ({len(data)} bytes)')
PY

echo "PRoot files are in $OUT"
