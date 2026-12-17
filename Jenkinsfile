// Builds and tests the project, builds the Docker images on the agent and deploys them to a staging server: the
// application (docker-compose.yaml) and, optionally, the micro-frontends (docker-compose.mfe.yaml, their own
// compose project with their own Traefik). The images travel over ssh (docker save | docker load), so the staging
// server needs Docker with the compose plugin, but no source tree and no build tools; it only gets the compose files
// and the configuration they mount (traefik/, keycloak/, debezium/, observability/).
//
// The shell steps read the parameters as environment variables (single-quoted Groovy strings: no Groovy
// interpolation into the shell).
pipeline {
    agent any
    parameters {
        string(name: 'staging_server', defaultValue: 'staging-server', description: 'Staging server (ssh host)')
        string(name: 'user', defaultValue: 'user', description: 'ssh user on the staging server (needs sudo for docker)')
        string(name: 'approvers', defaultValue: '', description: 'Jenkins user ids/groups who may approve the deployment (comma-separated); empty = anyone who may build the job')
        string(name: 'deploy_dir', defaultValue: 'booksmanagement', description: 'Directory on the staging server (relative to the user\'s home or absolute) for the compose files and their configuration')
        string(name: 'public_host', defaultValue: '', description: 'Host name browsers use to reach staging (BM_PUBLIC_HOST); empty = staging_server')
        string(name: 'maven_profiles', defaultValue: '', description: 'Maven build profiles (comma-separated)')
        string(name: 'maven_params', defaultValue: '', description: 'Maven build parameters')
        booleanParam(name: 'no_build', defaultValue: false, description: 'Skip mvn build')
        booleanParam(name: 'no_test', defaultValue: true, description: 'Skip mvn test')
        booleanParam(name: 'build_docker', defaultValue: true, description: 'Build the Docker images (needed to deploy)')
        booleanParam(name: 'deploy', defaultValue: true, description: 'Deploy to the staging server (asks for approval)')
        string(name: 'docker_services', defaultValue: '', description: 'Application compose services to deploy (empty = all)')
        booleanParam(name: 'deploy_mfe', defaultValue: true, description: 'Also deploy the micro-frontends (docker-compose.mfe.yaml, own Traefik)')
        string(name: 'mfe_services', defaultValue: '', description: 'Micro-frontend compose services to deploy (empty = all)')
    }
    triggers {
        pollSCM('* * * * *')
    }

    stages {
        stage('packaging') {
            steps {
                script {
                    if (params.no_build) {
                        echo 'Maven build ignored'
                    } else {
                        sh './mvnw -B clean package -DskipTests ${maven_profiles:+-P$maven_profiles} $maven_params'
                    }
                    if (params.build_docker) {
                        echo 'Build Docker images'
                        sh 'docker compose build'
                        if (params.deploy_mfe) {
                            sh 'docker compose -f docker-compose.mfe.yaml build'
                        }
                    }
                }
            }
        }
        stage('testing') {
            steps {
                script {
                    if (params.no_test) {
                        echo 'Maven test ignored'
                    } else {
                        sh './mvnw -B verify ${maven_profiles:+-P$maven_profiles} $maven_params'
                    }
                }
            }
            post {
                success {
                    archiveArtifacts artifacts: '**/target/*.jar', allowEmptyArchive: true
                }
            }
        }
        stage('Deploy to Staging') {
            when {
                expression { params.deploy }
            }
            steps {
                script {
                    if (!params.build_docker) {
                        error 'Deploying needs the images of this build: enable build_docker'
                    }
                }
                timeout(time: 3, unit: 'DAYS') {
                    script {
                        if (params.approvers?.trim()) {
                            input message: "Deploy this build to ${params.staging_server}?", submitter: params.approvers.trim()
                        } else {
                            input message: "Deploy this build to ${params.staging_server}?"
                        }
                    }
                }
                echo "Copying the configuration to ${params.staging_server}:${params.deploy_dir}"
                sh '''
                    ssh "$user@$staging_server" "mkdir -p '$deploy_dir'"
                    scp -r docker-compose.yaml docker-compose.mfe.yaml debezium traefik keycloak observability "$user@$staging_server:$deploy_dir/"
                '''
                echo 'Transferring the images built by this run'
                script {
                    def files = params.deploy_mfe ? '-f docker-compose.yaml -f docker-compose.mfe.yaml' : '-f docker-compose.yaml'
                    withEnv(["COMPOSE_FILES=${files}"]) {
                        // only the images built from this repository (bm/*); the others are pulled on the server
                        sh '''
                            images=$(for f in $COMPOSE_FILES; do [ "$f" = -f ] || docker compose -f "$f" config --images; done | grep '^bm/' | sort -u)
                            echo "$images"
                            docker save $images | gzip | ssh "$user@$staging_server" 'gunzip | sudo docker load'
                        '''
                    }
                }
                echo "Starting the application on ${params.staging_server}"
                sh '''
                    host=${public_host:-$staging_server}
                    no_deps=${docker_services:+--no-deps}
                    ssh "$user@$staging_server" "cd '$deploy_dir' && sudo env BM_PUBLIC_HOST='$host' BM_PUBLIC_IP=0.0.0.0 docker compose up -d --no-build --remove-orphans $no_deps $docker_services"
                '''
                script {
                    // The micro-frontends are a separate compose project (bm-mfe) with their own Traefik; they call
                    // the application's APIs cross-origin, so they are deployed after it.
                    if (params.deploy_mfe) {
                        echo "Starting the micro-frontends on ${params.staging_server}"
                        sh '''
                            host=${public_host:-$staging_server}
                            ssh "$user@$staging_server" "cd '$deploy_dir' && sudo env BM_PUBLIC_HOST='$host' BM_PUBLIC_IP=0.0.0.0 docker compose -f docker-compose.mfe.yaml up -d --no-build --remove-orphans $mfe_services"
                        '''
                    }
                }
            }
        }
    }
}
