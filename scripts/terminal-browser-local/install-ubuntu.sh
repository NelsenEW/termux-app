set -euo pipefail
UBUNTU_ROOT="$HOME/.local/share/terminal-browser-local/ubuntu"
UBUNTU_MIRROR="https://ports.ubuntu.com/ubuntu-ports"
UBUNTU_SUITES="noble-updates noble-security noble"
UBUNTU_PACKAGES=(
  libgtk-3-0t64 libgdk-pixbuf-2.0-0 libatk1.0-0t64 libatk-bridge2.0-0t64 libatspi2.0-0t64
  libcups2t64 libavahi-client3 libavahi-common3 libnss3 libnspr4 libudev1 libxdamage1
  libjpeg8 libjpeg-turbo8 libxml2 libicu74
  libpulse0 libsndfile1 libasyncns0 libapparmor1 libsystemd0 libgcrypt20 libgpg-error0
  libflac12t64 libvorbis0a libvorbisenc2 libogg0 libopus0 libmpg123-0t64 libmp3lame0
)

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

for suite in $UBUNTU_SUITES; do
  for component in main universe; do
    curl -fsSL "$UBUNTU_MIRROR/dists/$suite/$component/binary-arm64/Packages.xz" | xz -d >> "$TMP/Packages"
    printf '\n' >> "$TMP/Packages"
  done
done

mkdir -p "$UBUNTU_ROOT"
for package in "${UBUNTU_PACKAGES[@]}"; do
  file="$(awk -v want="$package" '
    /^Package: / { name = $2 }
    /^Filename: / && name == want { print $2; exit }
  ' "$TMP/Packages")"
  if [ -z "$file" ]; then
    echo "ubuntu has no $package" >&2
    exit 1
  fi
  echo "fetching $package from ubuntu"
  curl -fsSL "$UBUNTU_MIRROR/$file" -o "$TMP/package.deb"
  expected="$(awk -v want="$package" '
    /^Package: / { name = $2 }
    /^SHA256: / && name == want { print $2; exit }
  ' "$TMP/Packages")"
  echo "$expected  $TMP/package.deb" | sha256sum -c -
  printf '%s %s %s\n' "$package" "$file" "$expected" >> "$UBUNTU_ROOT/packages.sha256"
  dpkg-deb -x "$TMP/package.deb" "$UBUNTU_ROOT"
done
