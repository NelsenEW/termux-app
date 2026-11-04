set -e
GLIBC_PACKAGES=(
  glibc-repo glibc patchelf-glibc
  glib-glibc libcairo-glibc pango-glibc harfbuzz-glibc freetype-glibc fontconfig-glibc ttf-dejavu-glibc
  libx11-glibc libxcomposite-glibc libxext-glibc libxfixes-glibc libxrandr-glibc libxcb-glibc
  libxkbcommon-glibc libxcursor-glibc libxi-glibc libxinerama-glibc libepoxy-glibc
  alsa-lib-glibc dbus-glibc libexpat-glibc mesa-glibc libdrm-glibc gnutls-glibc libsqlite-glibc
)


apt-get install -y "${GLIBC_PACKAGES[@]}" pulseaudio
