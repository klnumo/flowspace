pipeline {
    agent any
    stages {
        stage('Backend tests') {
            steps {
                sh 'mvn -B -f software/backend/pom.xml test'
            }
        }
        stage('Frontend checks') {
            steps {
                sh 'cd software/frontend && npm ci && npm run build && npm run lint'
            }
        }
        stage('Production configuration') {
            steps {
                sh 'for script in infra/prod/preflight.sh infra/prod/postgres/init-databases.sh infra/backup/*.sh; do bash -n "$script" || exit 1; done'
                sh 'docker compose -f docker-compose.prod.yml --env-file .env.prod.example --profile monitoring config --quiet'
            }
        }
        // Check builds only. The production images (TLS nginx, OIDC-only frontend, Keycloak, PostgreSQL) are
        // built on the server from docker-compose.prod.yml, because the public URL is part of the frontend build.
        stage('Container build') {
            steps {
                sh 'docker build -t flowspace/backend:${BUILD_NUMBER} software/backend'
                sh 'docker build -t flowspace/frontend:${BUILD_NUMBER} software/frontend'
            }
        }
    }
    post {
        always {
            junit testResults: 'software/backend/target/surefire-reports/*.xml', allowEmptyResults: true
        }
    }
}
