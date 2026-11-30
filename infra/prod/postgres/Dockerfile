# PostgreSQL with separate databases and roles for the application and Keycloak.
FROM postgres:16.15
COPY init-databases.sh /docker-entrypoint-initdb.d/10-init-databases.sh
# The build context may carry restrictive permissions (shared folders).
RUN chmod 0755 /docker-entrypoint-initdb.d/10-init-databases.sh
