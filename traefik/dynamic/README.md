Empty on purpose: Traefik's file provider (`../traefik.yml`) reads this directory. With `docker-compose.tls.yaml`, `../tls/` is
mounted in its place. Routes don't belong here but on the containers' labels.
