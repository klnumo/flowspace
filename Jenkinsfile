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
