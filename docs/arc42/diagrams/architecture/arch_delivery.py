"""From a commit to a running stack: GitOps to Kubernetes, Jenkins to the staging host."""
from diagrams import Cluster
from diagrams.k8s.ecosystem import Helm
from diagrams.onprem.ci import GithubActions, GitlabCI, Jenkins
from diagrams.onprem.client import User
from diagrams.onprem.container import Docker
from diagrams.onprem.gitops import Argocd
from diagrams.onprem.network import Traefik
from diagrams.onprem.vcs import Git

from style import DELIVERY, flow, picture

with picture("arch_delivery", "CI/CD: GitOps to Kubernetes, Jenkins to staging", direction="LR"):
    developer = User("Developer")
    with Cluster("Git repository"):
        code = Git("code, charts")
        values = Git("k8s/argocd/envs/<env>.yaml\n(image tag)")
    with Cluster("Pipelines: test, build, publish"):
        github = GithubActions("GitHub Actions")
        gitlab = GitlabCI("GitLab CI/CD")
    jenkins = Jenkins("Jenkins\n(approval before deploying)")
    registry = Docker("Image registry\nGHCR / GitLab")
    with Cluster("Kubernetes cluster"):
        argocd = Argocd("Argo CD\n(app of apps)")
        traefik = Traefik("Traefik")
        chart = Helm("booksmanagement")
    staging = Docker("Staging host\n(Docker compose)")

    developer >> flow("push", DELIVERY) >> code
    code >> flow(color=DELIVERY) >> [github, gitlab, jenkins]
    for pipeline in (github, gitlab):
        pipeline >> flow("bm/* images", DELIVERY) >> registry
        pipeline >> flow("commits the tag", DELIVERY) >> values
    values << flow("polls", style="dashed") << argocd
    argocd >> flow("syncs, prunes, self-heals", DELIVERY) >> [traefik, chart]
    registry << flow("pulls images", style="dashed") << chart
    jenkins >> flow("images, compose files (ssh)", DELIVERY) >> staging
