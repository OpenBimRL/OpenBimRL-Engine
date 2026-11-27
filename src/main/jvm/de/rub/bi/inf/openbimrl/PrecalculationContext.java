package de.rub.bi.inf.openbimrl;

import java.util.*;

/**
 * A container holding all necessary information for traversing and executing the precalculation graph.
 * The context preforms a topological sort on the incoming data graph to enable an execution that is not
 * dependent on the occuence of nodes and edges in the document.
 *
 * @author Marcel Stepien, Andre Vonthron
 */
public class PrecalculationContext {

    private PrecalculationsType precalculations = null;
    private final HashMap<String, NodeProxy> nodeProxies = new HashMap<>(); //node.id, nodeProxy
    private final HashMap<String, EdgeProxy> edgeProxies = new HashMap<>(); //edge.id, edgeProxy

    private ArrayList<NodeType> nodes = null;
    private ArrayList<EdgeType> edges = null;
    private ArrayList<GroupType> groups = null;

    public PrecalculationContext(PrecalculationsType precalculations) {
        this.precalculations = precalculations;

        nodes = new ArrayList<NodeType>();
        edges = new ArrayList<EdgeType>();
        groups = new ArrayList<GroupType>();

        if (precalculations == null) {
            return;
        }

        Map<String, ClusterType> clusters = new HashMap<>();
        flatten(precalculations.getNodeOrGroupOrCluster(), nodes, edges, groups, clusters);
        rewriteClusterEdges(edges, clusters);

        //create NodeProxies from Nodes
        for (NodeType node : nodes) {
            NodeProxy nodeProxy = new NodeProxy(node);
            nodeProxies.put(node.getId(), nodeProxy);
        }

        //Create EdgeProxies and associate NodeProxies
        for (EdgeType edge : edges) {
            EdgeProxy edgeProxy = new EdgeProxy(edge);
            edgeProxies.put(edgeProxy.getEdge().getId(), edgeProxy);

            //Set edge targets and node inputs
            if (edge.getTarget() != null && edge.getTargetHandle() != null) {
                NodeProxy nodeProxy = nodeProxies.get(edge.getTarget());
                if (nodeProxy != null) {
                    nodeProxy.setInputEdge(edgeProxy, edge.getTargetHandle());
                    edgeProxy.setTargetNode(nodeProxy);
                }
            }

            //Set edge sources and node outputs
            if (edge.getSource() != null && edge.getSourceHandle() != null) {
                NodeProxy nodeProxy = nodeProxies.get(edge.getSource());
                if (nodeProxy != null) {
                    nodeProxy.setOutputEdge(edgeProxy, edge.getSourceHandle());
                    edgeProxy.setSourceNode(nodeProxy);
                }
            }
        }

    }

    public NodeProxy getNodeProxy(NodeType node) {
        return nodeProxies.get(node.getId());
    }

    public NodeProxy getNodeProxy(String nodeId) {
        return nodeProxies.get(nodeId);
    }

    public ArrayList<NodeType> getGraphNodes() {
        return nodes;
    }

    public ArrayList<GroupType> getGroups() {
        return groups;
    }

    public List<NodeType> getGraphSortedNodes() {

        // List where we'll be storing the topological order
        List<NodeType> order = new ArrayList<>();

        // Map which indicates if a node is visited (has been processed by the algorithm)
        Map<String, Boolean> visited = new HashMap<>();
        for (NodeProxy tmp : nodeProxies.values()) {
            visited.put(tmp.getNode().getId(), false);
        }

        // We go through the nodes
        for (NodeProxy tmp : nodeProxies.values()) {
            if (!visited.get(tmp.getNode().getId()))
                topoSort(tmp.getNode().getId(), visited, order);
        }

        // We reverse the order we constructed to get the proper toposorting
        Collections.reverse(order);

        return order;
    }

    private void topoSort(String v, Map<String, Boolean> visited, List<NodeType> order) {
        // Mark the current node as visited
        visited.replace(v, true);

        // We reuse the algorithm on all adjacent nodes to the current node
        for (EdgeProxy edge : nodeProxies.get(v).getOutputEdges()) {
            String neighborId = edge.getEdge().getTarget();
            if (neighborId == null || !visited.containsKey(neighborId)) {
                continue;
            }
            if (!visited.get(neighborId))
                topoSort(neighborId, visited, order);
        }

        // Put the current node in the array
        order.add(nodeProxies.get(v).getNode());
    }

    /**
     * Nodes, edges and groups from a precalculation graph, including cluster subgraphs.
     * Cluster elements themselves are not executable nodes; their subgraph is inlined and
     * edges that address a cluster port are retargeted at {@code <clusterId>_I_<n>} /
     * {@code <clusterId>_O_<n>}.
     */
    public static void flatten(List<Object> entries, List<NodeType> nodes, List<EdgeType> edges,
                               List<GroupType> groups, Map<String, ClusterType> clusters) {
        if (entries == null) {
            return;
        }
        for (Object entry : entries) {
            if (entry instanceof NodeType) {
                nodes.add((NodeType) entry);
            } else if (entry instanceof EdgeType) {
                edges.add((EdgeType) entry);
            } else if (entry instanceof GroupType) {
                groups.add((GroupType) entry);
            } else if (entry instanceof ClusterType) {
                ClusterType cluster = (ClusterType) entry;
                if (cluster.getId() != null) {
                    clusters.put(cluster.getId(), cluster);
                }
                if (cluster.getSubGraph() != null) {
                    flatten(cluster.getSubGraph().getNodeOrClusterOrGroup(), nodes, edges, groups, clusters);
                }
            }
        }
    }

    public static List<NodeType> flattenNodes(PrecalculationsType precalculations) {
        ArrayList<NodeType> nodes = new ArrayList<>();
        if (precalculations == null) {
            return nodes;
        }
        flatten(precalculations.getNodeOrGroupOrCluster(), nodes, new ArrayList<EdgeType>(),
                new ArrayList<GroupType>(), new HashMap<String, ClusterType>());
        return nodes;
    }

    private static void rewriteClusterEdges(List<EdgeType> edges, Map<String, ClusterType> clusters) {
        if (clusters.isEmpty()) {
            return;
        }
        for (EdgeType edge : edges) {
            if (edge.getTarget() != null && clusters.containsKey(edge.getTarget())) {
                int handle = edge.getTargetHandle() == null ? 0 : edge.getTargetHandle();
                edge.setTarget(edge.getTarget() + "_I_" + handle);
                edge.setTargetHandle(0);
            }
            if (edge.getSource() != null && clusters.containsKey(edge.getSource())) {
                int handle = edge.getSourceHandle() == null ? 0 : edge.getSourceHandle();
                edge.setSource(edge.getSource() + "_O_" + handle);
                edge.setSourceHandle(0);
            }
        }
    }

}
