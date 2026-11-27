# Third-party sources (Bazel)

`BVH` is not on Maven Central. Bazel builds it from a pinned GitHub source
archive declared in `MODULE.bazel` with Bzlmod `use_repo_rule(..., "http_archive")`
(not WORKSPACE-era `http_archive`). The OpenBimRL JAXB model is source in this
repo, not an external archive.

| Target | Upstream | Pin |
|--------|----------|-----|
| `@bvh_src//:bvh` | [RUB-Informatik-im-Bauwesen/Maven-Bounding-Volume-Hierarchy](https://github.com/RUB-Informatik-im-Bauwesen/Maven-Bounding-Volume-Hierarchy) | `d92129c5af88743e19b9ab801f69e3fb72baf46d` |

`nlohmann/json` is owned by the `openbimrl_native` module (`src/main/cpp/MODULE.bazel`),
not this directory.

Overlay BUILD files:

- `bvh.BUILD` — `java_library` + `j3d-core` / `vecmath`

Do not commit `*.jar` under this directory; refresh pins by updating the
commit + `sha256` in `MODULE.bazel`.
