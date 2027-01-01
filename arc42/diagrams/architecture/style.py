"""Shared look of the architecture diagrams, and icons for products Diagrams has none for."""
from diagrams import Diagram, Edge
from diagrams.onprem.container import Docker

# No icon in Diagrams 0.25: shown as plain containers
Debezium = Keycloak = Mailpit = Portainer = SocketProxy = Docker


def picture(name: str, title: str, direction: str = "TB", **graph: str) -> Diagram:
    """The PNG <name>.png in the working directory (PNG, because an SVG would only link to the icon files)."""
    return Diagram(title, filename=name, direction=direction, show=False, outformat="png",
                   graph_attr={"fontname": "Liberation Sans", "fontsize": "22", "labelloc": "t", "pad": "0.4",
                               "splines": "spline", "nodesep": "0.7", "ranksep": "1.1", "dpi": "80", **graph},
                   node_attr={"fontname": "Liberation Sans", "fontsize": "13"},
                   edge_attr={"fontname": "Liberation Sans", "fontsize": "12", "color": "#555555"})


def flow(label: str = "", color: str = "#555555", both: bool = False, **attrs: str) -> Edge:
    """An arrow; both = with a head at each end."""
    return Edge(label=label, color=color, fontcolor=color, forward=True if both else None, reverse=True if both else None,
                **attrs)


HTTP = "#1168bd"
EVENTS = "#b45309"
TELEMETRY = "#6b7280"
DELIVERY = "#15803d"
