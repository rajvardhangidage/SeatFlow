# syntax=docker/dockerfile:1
# --- Stage 1: build the static files (HTML, JS, CSS) ---
# The output is the same for every CPU, so this stage runs natively on the build machine.
FROM --platform=$BUILDPLATFORM node:26.14.0-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

# --- Stage 2: serve them with nginx, as the non-root "nginx" user (uid 101) on port 8080 ---
# Mainline 1.31 (odd minor) rather than stable 1.30: nginx recommends mainline, and it gets every fix first.
# (Ports below 1024 need root, so the unprivileged image listens on 8080.)
FROM nginxinc/nginx-unprivileged:1.31.2-alpine
# Install the OS security fixes published since the base image was built (needs root for a moment).
USER root
RUN apk upgrade --no-cache
USER 101
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 8080
