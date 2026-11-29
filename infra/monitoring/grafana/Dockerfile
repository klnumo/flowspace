# Provisioning и дашборды запекаются в образ (см. prometheus/Dockerfile: bind-mount с vboxsf не читается контейнером).
FROM grafana/grafana:11.3.0
USER root
COPY grafana/provisioning /etc/grafana/provisioning
COPY grafana/dashboards /etc/grafana/dashboards
RUN chmod -R a+rX /etc/grafana/provisioning /etc/grafana/dashboards
USER 472
