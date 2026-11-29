# Конфиг запекается в образ: bind-mount с общей папки (vboxsf) не даёт читать файл пользователю контейнера.
FROM prom/prometheus:v2.55.1
COPY prometheus.yml /etc/prometheus/prometheus.yml
USER root
RUN chmod -R a+rX /etc/prometheus
USER nobody
