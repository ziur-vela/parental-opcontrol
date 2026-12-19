# Copyright (c) 2026 Ziur / OpControl IT Solutions
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

FROM eclipse-temurin:21-jdk-noble

RUN apt-get update \
    && apt-get install -y --no-install-recommends unzip curl ca-certificates \
    && rm -rf /var/lib/apt/lists/*

ARG ANDROID_CMDLINE_TOOLS=13114758
RUN mkdir -p /opt/android-cmdline \
    && curl -fsSL "https://dl.google.com/android/repository/commandlinetools-linux-${ANDROID_CMDLINE_TOOLS}_latest.zip" -o /tmp/cmdline-tools.zip \
    && unzip -q /tmp/cmdline-tools.zip -d /opt/android-cmdline \
    && mv /opt/android-cmdline/cmdline-tools /opt/android-cmdline/latest \
    && rm /tmp/cmdline-tools.zip

ENV ANDROID_CMDLINE_TOOLS_DIR=/opt/android-cmdline/latest/bin
