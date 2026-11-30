# Конфиг запекается в образ: bind-mount с общей папки (vboxsf) не даёт читать файл пользователю контейнера.
FROM prom/prometheus:v2.55.1
# Production passes PROMETHEUS_CONFIG=prometheus.prod.yml (scrape with the metrics account).
ARG PROMETHEUS_CONFIG=prometheus.yml
COPY ${PROMETHEUS_CONFIG} /etc/prometheus/prometheus.yml
USER root
RUN chmod -R a+rX /etc/prometheus
USER nobody
