FROM debian:bookworm-slim

ENV DEBIAN_FRONTEND=noninteractive \
    PYTHONUNBUFFERED=1 \
    PATH="/home/teras-agent/.local/bin:${PATH}"

RUN apt-get update && apt-get install -y --no-install-recommends \
    bash ca-certificates curl git gnupg jq openssh-client \
    python3 python3-pip python3-venv ffmpeg unzip xz-utils \
    && curl -fsSL https://deb.nodesource.com/setup_22.x | bash - \
    && apt-get install -y --no-install-recommends nodejs \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --create-home --uid 10002 --shell /bin/bash teras-agent

USER teras-agent
WORKDIR /home/teras-agent

RUN curl -fsSL https://antigravity.google/cli/install.sh | bash \
    && agy --version

COPY --chown=teras-agent:teras-agent runner.py /home/teras-agent/runner.py

WORKDIR /workspace
EXPOSE 8788
CMD ["python3", "/home/teras-agent/runner.py"]
