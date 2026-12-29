# syntax=docker/dockerfile:1
# Run on local Docker Desktop with --platform linux/amd64.
FROM rust:1-bookworm AS build
RUN apt-get update && apt-get install -y --no-install-recommends \
    gcc-mingw-w64-x86-64 g++-mingw-w64-x86-64 libfontconfig1-dev \
    libxkbcommon-dev libwayland-dev libx11-dev libxcb1-dev libx11-xcb-dev \
    fonts-dejavu-core pkg-config cmake perl nasm file && rm -rf /var/lib/apt/lists/* \
    && rustup target add x86_64-pc-windows-gnu
ENV CARGO_TARGET_X86_64_PC_WINDOWS_GNU_LINKER=x86_64-w64-mingw32-gcc \
    CC_x86_64_pc_windows_gnu=x86_64-w64-mingw32-gcc \
    CXX_x86_64_pc_windows_gnu=x86_64-w64-mingw32-g++ \
    AR_x86_64_pc_windows_gnu=x86_64-w64-mingw32-ar \
    CARGO_BUILD_JOBS=4
WORKDIR /src/desktop
COPY app/src/main/res/drawable-xhdpi/ /src/app/src/main/res/drawable-xhdpi/
COPY desktop/ ./
RUN --mount=type=cache,target=/usr/local/cargo/registry \
    --mount=type=cache,target=/src/desktop/target \
    set -eu; mkdir -p /out/linux /out/windows; \
    cargo test --locked; \
    cargo build --locked --release; \
    install -m755 target/release/safe-plus-plus /out/linux/; \
    file /out/linux/safe-plus-plus | grep 'ELF 64-bit.*x86-64'; \
    cargo build --locked --release --target x86_64-pc-windows-gnu; \
    cp target/x86_64-pc-windows-gnu/release/safe-plus-plus.exe /out/windows/; \
    file /out/windows/safe-plus-plus.exe | grep 'PE32+.*x86-64'; \
    for dll in libwinpthread-1.dll libgcc_s_seh-1.dll libstdc++-6.dll; do \
        if x86_64-w64-mingw32-objdump -p /out/windows/safe-plus-plus.exe | grep -Fiq "DLL Name: $dll"; then \
            cp "$(x86_64-w64-mingw32-g++ -print-file-name="$dll")" /out/windows/; \
        fi; \
    done
FROM scratch
COPY --from=build /out/ /
