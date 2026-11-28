#include <jni.h>

#include "DetourAlloc.h"
#include "DetourCommon.h"
#include "DetourNavMesh.h"
#include "DetourNavMeshBuilder.h"
#include "DetourNavMeshQuery.h"
#include "DetourNode.h"
#include "Recast.h"
#include "RecastAlloc.h"

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <new>
#include <stdexcept>
#include <vector>

namespace {

constexpr int verticesPerPolygon = 6;
constexpr int boxFloats = 7;
constexpr int tileSide = 16, haloBlocks = 2;
constexpr int buildSide = tileSide + 2 * haloBlocks;
constexpr int maxTiles = 16, maxPolysPerTile = 4096;
constexpr int maxBoxes = 16384;
constexpr float cellSize = 1.f / 8;
constexpr float cellHeight = 1.f / 16;
constexpr int maxTileBytes = 8 * 1024 * 1024;
constexpr int maxNodes = 4096, maxTargets = 4096;
constexpr int maxPath = 1024;

// Keep the scratch state with the existing Java worker. Each call rebinds it
// to a pinned mesh, and never calls through its prior mesh pointer.
thread_local dtNavMeshQuery query;
// Recast temporaries belong to a single bake. JNI heap limits do not constrain
// these allocations and upstream may not unwind every intermediate array.
class RecastAllocations {
    struct alignas(std::max_align_t) Block {
        RecastAllocations* owner;
        Block* previous;
        Block* next;
        std::size_t bytes;
    };
    static constexpr std::size_t budget = 64 * 1024 * 1024;
    static thread_local RecastAllocations* active;
    Block* head = nullptr;
    std::size_t used = 0;

public:
    RecastAllocations() { active = this; }
    RecastAllocations(const RecastAllocations&) = delete;
    RecastAllocations& operator=(const RecastAllocations&) = delete;
    ~RecastAllocations() {
        while (head) free(head + 1);
        active = nullptr;
    }

    static void* allocate(std::size_t bytes, rcAllocHint) {
        if (!active || bytes > budget - sizeof(Block) || bytes + sizeof(Block) > budget - active->used)
            throw std::runtime_error("Recast tile exhausted its native allocation budget");
        const auto total = bytes + sizeof(Block);
        auto* storage = std::malloc(total);
        if (!storage) throw std::bad_alloc();
        auto* block = new (storage) Block{active, nullptr, active->head, total};
        if (active->head) active->head->previous = block;
        active->head = block;
        active->used += total;
        return block + 1;
    }

    static void free(void* pointer) {
        if (!pointer) return;
        auto* block = static_cast<Block*>(pointer) - 1;
        auto* owner = block->owner;
        if (block->previous) block->previous->next = block->next;
        else owner->head = block->next;
        if (block->next) block->next->previous = block->previous;
        owner->used -= block->bytes;
        std::free(block);
    }
};
thread_local RecastAllocations* RecastAllocations::active = nullptr;


void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}

template <typename Result, typename Operation>
Result withJavaException(JNIEnv* env, Result failure, Operation run) {
    try {
        return run();
    } catch (const std::exception& error) {
        if (!env->ExceptionCheck()) {
            jclass type = env->FindClass("java/lang/IllegalStateException");
            if (type) env->ThrowNew(type, error.what());
        }
        return failure;
    }
}

jbyteArray build(JNIEnv* env, jfloatArray input, int tileX, int tileZ, int minimumY, int windowHeight,
                 float height, float radius, float climb) {
    const int count = env->GetArrayLength(input);
    require(count >= boxFloats && count <= maxBoxes * boxFloats && count % boxFloats == 0,
            "Invalid Recast input size");
    require(tileX >= -16 && tileX <= 31 && tileZ >= -16 && tileZ <= 31
            && minimumY >= -4096 && minimumY <= 4096 && windowHeight >= 1 && windowHeight <= 96, "Invalid Recast tile address");
    require(std::isfinite(height) && height >= .1f && height <= 4
            && std::isfinite(radius) && radius >= .1f && radius <= 2
            && std::isfinite(climb) && climb >= 0 && climb <= 2, "Invalid Recast agent parameters");

    std::vector<float> boxes(count);
    env->GetFloatArrayRegion(input, 0, count, boxes.data());
    if (env->ExceptionCheck()) return nullptr;

    rcConfig config{};
    config.cs = cellSize;
    config.ch = cellHeight;
    config.walkableHeight = int(std::ceil(height / cellHeight));
    config.walkableRadius = int(std::ceil(radius / cellSize));
    config.walkableClimb = int(std::floor(climb / cellHeight));
    config.maxEdgeLen = int(12.f / cellSize);
    config.maxSimplificationError = 1.1f;
    config.maxVertsPerPoly = verticesPerPolygon;
    config.detailSampleDist = cellSize * 6;
    config.detailSampleMaxError = cellHeight;
    config.tileSize = int(tileSide / cellSize);
    config.borderSize = int(haloBlocks / cellSize);
    config.bmin[0] = float(tileX * tileSide - haloBlocks);
    config.bmin[1] = float(minimumY - 1);
    config.bmin[2] = float(tileZ * tileSide - haloBlocks);
    config.bmax[0] = config.bmin[0] + buildSide;
    config.bmax[1] = float(minimumY + windowHeight) + height + 2;
    config.bmax[2] = config.bmin[2] + buildSide;
    rcCalcGridSize(config.bmin, config.bmax, cellSize, &config.width, &config.height);

    RecastAllocations allocations;
    rcContext context(false);
    rcHeightfield field;
    require(rcCreateHeightfield(&context, field, config.width, config.height, config.bmin, config.bmax,
            cellSize, cellHeight), "Cannot allocate Recast heightfield");
    for (int offset = 0; offset < count; offset += boxFloats) {
        const float* box = boxes.data() + offset;
        for (int i = 0; i < 6; ++i) require(std::isfinite(box[i]) && box[i] >= -1 && box[i] <= 98,
                "Invalid Recast collision coordinate");
        require(box[0] < box[3] && box[1] < box[4] && box[2] < box[5], "Invalid Recast collision box");
        const int minX = std::max(0, int(std::floor(box[0] / cellSize)));
        const int maxX = std::min(config.width, int(std::ceil(box[3] / cellSize)));
        const int minZ = std::max(0, int(std::floor(box[2] / cellSize)));
        const int maxZ = std::min(config.height, int(std::ceil(box[5] / cellSize)));
        const auto bottom = static_cast<unsigned short>(std::floor((box[1] + 1) / cellHeight));
        const auto top = static_cast<unsigned short>(std::ceil((box[4] + 1) / cellHeight));
        const unsigned char area = box[6] != 0 ? RC_WALKABLE_AREA : RC_NULL_AREA;
        for (int x = minX; x < maxX; ++x) {
            for (int z = minZ; z < maxZ; ++z) {
                require(rcAddSpan(&context, field, x, z, bottom, top, area, 0), "Cannot add Recast solid span");
            }
        }
    }
    rcFilterLedgeSpans(&context, config.walkableHeight, config.walkableClimb, field);
    rcFilterWalkableLowHeightSpans(&context, config.walkableHeight, field);

    rcCompactHeightfield compact;
    require(rcBuildCompactHeightfield(&context, config.walkableHeight, config.walkableClimb, field, compact),
            "Cannot compact Recast heightfield");
    if (compact.spanCount == 0) return env->NewByteArray(0);
    require(rcErodeWalkableArea(&context, config.walkableRadius, compact), "Cannot erode navigation geometry");
    require(rcBuildRegionsMonotone(&context, compact, config.borderSize, 0, 0), "Cannot partition navigation geometry");

    rcContourSet contours;
    require(rcBuildContours(&context, compact, config.maxSimplificationError, config.maxEdgeLen, contours),
            "Cannot build Recast contours");
    if (contours.nconts == 0) return env->NewByteArray(0);
    rcPolyMesh mesh;
    require(rcBuildPolyMesh(&context, contours, config.maxVertsPerPoly, mesh), "Cannot build Recast polygon mesh");
    if (mesh.npolys == 0) return env->NewByteArray(0);
    require(mesh.npolys <= maxPolysPerTile, "Recast tile exceeds the polygon budget");
    rcPolyMeshDetail detail;
    require(rcBuildPolyMeshDetail(&context, mesh, compact, config.detailSampleDist, config.detailSampleMaxError, detail),
            "Cannot build Recast height detail");
    for (int i = 0; i < mesh.npolys; ++i) mesh.flags[i] = 1;

    dtNavMeshCreateParams params{};
    params.verts = mesh.verts;
    params.vertCount = mesh.nverts;
    params.tileX = tileX;
    params.tileY = tileZ;
    params.polys = mesh.polys;
    params.polyAreas = mesh.areas;
    params.polyFlags = mesh.flags;
    params.polyCount = mesh.npolys;
    params.nvp = mesh.nvp;
    params.detailMeshes = detail.meshes;
    params.detailVerts = detail.verts;
    params.detailVertsCount = detail.nverts;
    params.detailTris = detail.tris;
    params.detailTriCount = detail.ntris;
    params.walkableHeight = height;
    params.walkableRadius = radius;
    params.walkableClimb = climb;
    dtVcopy(params.bmin, mesh.bmin);
    dtVcopy(params.bmax, mesh.bmax);
    params.cs = cellSize;
    params.ch = cellHeight;
    params.buildBvTree = true;
    unsigned char* data = nullptr;
    int bytes = 0;
    require(dtCreateNavMeshData(&params, &data, &bytes), "Cannot create Detour mesh data");
    const std::unique_ptr<unsigned char, decltype(&dtFree)> tile(data, dtFree);
    require(bytes <= maxTileBytes, "Detour mesh exceeds its byte budget");
    jbyteArray result = env->NewByteArray(bytes);
    if (result) env->SetByteArrayRegion(result, 0, bytes, reinterpret_cast<const jbyte*>(tile.get()));
    return result;
}

dtNavMesh* meshAt(jlong handle) {
    return reinterpret_cast<dtNavMesh*>(static_cast<std::uintptr_t>(handle));
}

} // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM*, void*) {
    rcAllocSetCustom(RecastAllocations::allocate, RecastAllocations::free);
    return JNI_VERSION_1_8;
}

extern "C" JNIEXPORT jint JNICALL
Java_io_farfrontier_palemirror_frontier_v3_model_navigation_NativeRecastMesh_abiVersion0(JNIEnv*, jclass) {
    return 2;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_farfrontier_palemirror_frontier_v3_model_navigation_NativeRecastMesh_bake0(
        JNIEnv* env, jclass, jfloatArray solids, jint tileX, jint tileZ, jint minimumY, jint windowHeight,
        jfloat agentHeight, jfloat radius, jfloat climb) {
    return withJavaException<jbyteArray>(env, nullptr, [&] {
        return build(env, solids, tileX, tileZ, minimumY, windowHeight, agentHeight, radius, climb);
    });
}

extern "C" JNIEXPORT jlong JNICALL
Java_io_farfrontier_palemirror_frontier_v3_model_navigation_NativeRecastMesh_open0(
        JNIEnv* env, jclass, jobjectArray tileData) {
    return withJavaException<jlong>(env, 0, [&]() -> jlong {
        const int count = env->GetArrayLength(tileData);
        require(count > 0 && count <= maxTiles, "Invalid Detour tile count");
        dtNavMeshParams params{};
        params.tileWidth = tileSide;
        params.tileHeight = tileSide;
        params.maxTiles = count;
        params.maxPolys = maxPolysPerTile;
        auto mesh = std::make_unique<dtNavMesh>();
        require(dtStatusSucceed(mesh->init(&params)), "Cannot initialize tiled Detour mesh");
        for (int i = 0; i < count; ++i) {
            auto array = static_cast<jbyteArray>(env->GetObjectArrayElement(tileData, i));
            if (env->ExceptionCheck()) return 0;
            const int bytes = env->GetArrayLength(array);
            require(bytes >= int(sizeof(dtMeshHeader)) && bytes <= maxTileBytes, "Invalid Detour tile data size");
            std::unique_ptr<unsigned char, decltype(&dtFree)> tile(
                    static_cast<unsigned char*>(dtAlloc(bytes, DT_ALLOC_PERM)), dtFree);
            require(bool(tile), "Cannot allocate Detour tile");
            env->GetByteArrayRegion(array, 0, bytes, reinterpret_cast<jbyte*>(tile.get()));
            env->DeleteLocalRef(array);
            if (env->ExceptionCheck()) return 0;
            require(dtStatusSucceed(mesh->addTile(tile.get(), bytes, DT_TILE_FREE_DATA, 0, nullptr)),
                    "Cannot attach Detour tile");
            tile.release();
        }
        return static_cast<jlong>(reinterpret_cast<std::uintptr_t>(mesh.release()));
    });
}

extern "C" JNIEXPORT jint JNICALL
Java_io_farfrontier_palemirror_frontier_v3_model_navigation_NativeRecastMesh_query0(
        JNIEnv* env, jclass, jlong handle, jfloatArray endpoints, jfloatArray points) {
    return withJavaException<jint>(env, -3, [&] {
        require(dtStatusSucceed(query.init(meshAt(handle), maxNodes)), "Cannot initialize Detour query");
        const int inputSize = env->GetArrayLength(endpoints);
        require(inputSize >= 9 && inputSize <= 6 + maxTargets * 3 && inputSize % 3 == 0, "Invalid Detour target set");
        std::vector<float> input(inputSize);
        env->GetFloatArrayRegion(endpoints, 0, inputSize, input.data());
        if (env->ExceptionCheck()) return -3;
        for (float value : input) require(std::isfinite(value), "Nonfinite Detour query input");
        dtQueryFilter filter;
        dtPolyRef startRef = 0, goalRef = 0;
        float start[3], goal[3];
        const float* extents = input.data() + 3;
        require(dtStatusSucceed(query.findNearestPoly(input.data(), extents, &filter, &startRef, start)),
                "Cannot resolve Detour origin");
        if (!startRef) return -1;

        dtPolyRef path[maxPath];
        int count = 0, selected = 0;
        dtStatus status;
        if (inputSize == 9) {
            require(dtStatusSucceed(query.findNearestPoly(input.data() + 6, extents, &filter, &goalRef, goal)),
                    "Cannot resolve Detour endpoint");
            if (!goalRef) return -1;
            status = query.findPath(startRef, goalRef, start, goal, &filter, path, &count, maxPath);
        } else {
            // A connected search of the bounded tile window serves every endpoint.
            dtPolyRef explored[maxNodes];
            int exploredCount = 0;
            status = query.findPolysAroundCircle(startRef, start, float(maxTiles * tileSide), &filter, explored, nullptr, nullptr,
                    &exploredCount, maxNodes);
            require(dtStatusSucceed(status), "Detour target-set search failed");
            if (dtStatusDetail(status, DT_OUT_OF_NODES) || dtStatusDetail(status, DT_BUFFER_TOO_SMALL)) return -2;
            float best = INFINITY;
            for (int i = 6; i < inputSize; i += 3) {
                dtPolyRef ref = 0;
                float snapped[3];
                require(dtStatusSucceed(query.findNearestPoly(input.data() + i, extents, &filter, &ref, snapped)),
                        "Cannot resolve Detour target set");
                if (!ref) continue;
                const dtNode* node = query.getNodePool()->findNode(ref, 0);
                if (!node || !(node->flags & DT_NODE_CLOSED)) continue;
                const float cost = node->total + dtVdist(node->pos, snapped);
                if (cost < best) {
                    best = cost;
                    goalRef = ref;
                    dtVcopy(goal, snapped);
                    selected = (i - 6) / 3;
                }
            }
            if (!goalRef) return 0;
            status = query.getPathFromDijkstraSearch(goalRef, path, &count, maxPath);
        }
        require(dtStatusSucceed(status), "Detour path search failed");
        if (dtStatusDetail(status, DT_OUT_OF_NODES) || dtStatusDetail(status, DT_BUFFER_TOO_SMALL)) return -2;
        if (count == 0 || path[count - 1] != goalRef) return 0;

        const int capacity = (env->GetArrayLength(points) - 1) / 3;
        require(capacity > 0 && capacity <= maxPath, "Invalid Detour output capacity");
        float output[1 + maxPath * 3];
        output[0] = float(selected);
        status = query.findStraightPath(start, goal, path, count, output + 1, nullptr, nullptr, &count, capacity,
            DT_STRAIGHTPATH_ALL_CROSSINGS);
        require(dtStatusSucceed(status), "Cannot resolve Detour route points");
        if (dtStatusDetail(status, DT_BUFFER_TOO_SMALL)) return -2;
        env->SetFloatArrayRegion(points, 0, 1 + count * 3, output);
        return count;
    });
}

extern "C" JNIEXPORT void JNICALL
Java_io_farfrontier_palemirror_frontier_v3_model_navigation_NativeRecastMesh_close0(
        JNIEnv*, jclass, jlong handle) {
    delete meshAt(handle);
}
