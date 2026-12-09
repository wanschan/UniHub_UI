/**
 * circles-api — 圈子 HTTP 云函数（中间层）
 *
 * 通过 CloudBase PG HTTP API（PostgREST REST）+ pgstore HTTP API
 * 提供圈子动态的增删查、点赞、图片上传。以 service_role API Key 身份访问，
 * 客户端不直接持有数据库 / 存储凭据。
 *
 * 环境变量（部署时注入，勿写入源码）：
 *   TCB_ENV           — 环境 ID，如 cloud1-d6gdcca13b71e6566
 *   CLOUDBASE_APIKEY  — service_role 级别 API Key
 */

const http = require("http");
const { URL } = require("url");

// 通过 HTTP 网关访问时不要自行设置 CORS，网关会从安全域名白名单补全；
// 重复设置会拼成 "<origin>,*" 导致浏览器拒绝。
const CORS_HEADERS = {};

const ENV = process.env.TCB_ENV || "";
const APIKEY = process.env.CLOUDBASE_APIKEY || "";

const GATEWAY = `https://${ENV}.api.tcloudbasegateway.com`;
const RDB = `${GATEWAY}/v1/rdb/rest`;

const CIRCLE_NAMES = new Set(["考研互助", "二手书市", "美食探店", "电竞开黑"]);

function sendJson(res, statusCode, data) {
  res.writeHead(statusCode, {
    "Content-Type": "application/json; charset=utf-8",
    ...CORS_HEADERS,
  });
  res.end(JSON.stringify(data));
}

function sendOptions(res) {
  res.writeHead(204, CORS_HEADERS);
  res.end();
}

function readJsonBody(req, maxBytes) {
  const limit = maxBytes || 12 * 1024 * 1024; // 上传图片 base64 可能较大
  return new Promise((resolve, reject) => {
    const chunks = [];
    let size = 0;
    req.on("data", (chunk) => {
      size += chunk.length;
      if (size > limit) {
        reject(new Error("body too large"));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => {
      const raw = Buffer.concat(chunks).toString("utf8");
      if (!raw) return resolve({});
      try {
        resolve(JSON.parse(raw));
      } catch (e) {
        reject(new Error("invalid json body"));
      }
    });
    req.on("error", reject);
  });
}

const AUTH_HEADERS = {
  "Authorization": `Bearer ${APIKEY}`,
  "Content-Type": "application/json",
};

/** 调 PostgREST REST API（service_role 身份） */
async function rest(method, table, query, body, prefer) {
  let url = `${RDB}/${table}`;
  if (query) url += "?" + query;
  const headers = { ...AUTH_HEADERS };
  if (prefer) headers["Prefer"] = prefer;
  const res = await fetch(url, {
    method,
    headers,
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  let data;
  try {
    data = JSON.parse(text);
  } catch (e) {
    data = text;
  }
  if (!res.ok) {
    const msg = typeof data === "string" ? data : (data && (data.message || data.code)) || text;
    throw new Error(`pg rest ${res.status}: ${String(msg).slice(0, 300)}`);
  }
  return data;
}

/** 调 pgstore HTTP API */
async function storageReq(method, path, body, headers) {
  const res = await fetch(`${GATEWAY}${path}`, {
    method,
    headers: {
      "Authorization": `Bearer ${APIKEY}`,
      ...(body ? { "Content-Type": "application/octet-stream" } : {}),
      ...(headers || {}),
    },
    body: body || undefined,
  });
  const text = await res.text();
  let data = null;
  try {
    data = JSON.parse(text);
  } catch (e) {
    data = text;
  }
  if (!res.ok) {
    throw new Error(`storage http ${res.status}: ${typeof data === "string" ? data.slice(0, 200) : JSON.stringify(data).slice(0, 200)}`);
  }
  return data;
}

/** 上传图片到 circles bucket，返回可公开访问的 URL */
async function uploadImage(base64, mime, name) {
  const safeMime = (mime || "image/jpeg").toLowerCase();
  const ext = safeMime === "image/png" ? "png"
    : safeMime === "image/webp" ? "webp"
    : safeMime === "image/gif" ? "gif"
    : "jpg";
  const stem = String(name || "").replace(/[^a-zA-Z0-9_-]/g, "").slice(0, 24) || "img";
  const key = `${Date.now()}-${Math.random().toString(36).slice(2, 10)}-${stem}.${ext}`;

  const buf = Buffer.from(base64, "base64");
  if (buf.length === 0) throw new Error("empty image");
  if (buf.length > 8 * 1024 * 1024) throw new Error("image too large (max 8MB)");

  await storageReq("POST", `/v1/storages/object/circles/${key}`, buf, {
    "Content-Type": safeMime,
  });

  return {
    key,
    url: `${GATEWAY}/v1/storages/object/circles/${key}`,
  };
}

function now() {
  return new Date().toISOString();
}

/** 行 → 客户端 Post 结构 */
function rowToPost(r) {
  let images = [];
  try {
    images = Array.isArray(r.images) ? r.images : JSON.parse(r.images || "[]");
  } catch (e) {
    images = [];
  }
  return {
    id: r.id,
    circle: r.circle,
    authorName: r.author_name || "",
    ownerId: r.owner_id || "",
    content: r.content || "",
    images,
    likeCount: Number(r.like_count || 0),
    commentCount: Number(r.comment_count || 0),
    createdAt: r.created_at || now(),
  };
}

function toInt(v, fallback) {
  const n = parseInt(v, 10);
  return Number.isFinite(n) ? n : fallback;
}

// ---------------- 路由 ----------------

const server = http.createServer(async (req, res) => {
  if (req.method === "OPTIONS") return sendOptions(res);

  const url = new URL(req.url || "/", "http://127.0.0.1");
  const path = url.pathname;

  try {
    // 健康检查
    if (req.method === "GET" && path === "/health") {
      return sendJson(res, 200, { ok: true, ts: now() });
    }

    // 拉动态列表
    if (req.method === "GET" && path === "/posts") {
      const circle = (url.searchParams.get("circle") || "").trim();
      const sort = url.searchParams.get("sort") || "latest"; // latest | hot
      const limit = Math.min(toInt(url.searchParams.get("limit"), 20), 100);
      const offset = Math.max(toInt(url.searchParams.get("offset"), 0), 0);
      const ownerId = (url.searchParams.get("ownerId") || "").trim().slice(0, 128);

      const qs = new URLSearchParams();
      qs.set("select", "*");
      qs.set("order", sort === "hot" ? "like_count.desc,created_at.desc" : "created_at.desc");
      qs.set("limit", String(limit));
      qs.set("offset", String(offset));
      if (circle) qs.set("circle", `eq.${circle}`);

      const rows = await rest("GET", "circles_posts", qs.toString());
      const posts = rows.map(rowToPost);

      // 带当前用户身份时，补上每条「我是否点过赞」
      if (ownerId && posts.length > 0) {
        const ids = posts.map((p) => p.id).join(",");
        const likedRows = await rest(
          "GET",
          "circles_likes",
          `post_id=in.(${ids})&owner_id=eq.${encodeURIComponent(ownerId)}&select=post_id`,
        );
        const likedSet = new Set((Array.isArray(likedRows) ? likedRows : [])
          .map((r) => Number(r.post_id)));
        posts.forEach((p) => { p.likedByMe = likedSet.has(p.id); });
      } else {
        posts.forEach((p) => { p.likedByMe = false; });
      }
      return sendJson(res, 200, { posts });
    }

    // 发布动态
    if (req.method === "POST" && path === "/posts") {
      const body = await readJsonBody(req);
      const circle = String(body.circle || "").trim();
      const content = String(body.content || "").trim();
      const authorName = String(body.authorName || "").trim().slice(0, 40);
      const ownerId = String(body.ownerId || "").trim().slice(0, 128);
      const images = Array.isArray(body.images) ? body.images.slice(0, 9) : [];

      if (!CIRCLE_NAMES.has(circle)) return sendJson(res, 400, { error: "invalid circle" });
      if (!content) return sendJson(res, 400, { error: "content required" });
      if (!ownerId) return sendJson(res, 400, { error: "ownerId required" });

      const rows = await rest(
        "POST",
        "circles_posts",
        "select=*",
        {
          owner_id: ownerId,
          author_name: authorName,
          circle,
          content,
          images,
        },
        "return=representation",
      );
      const created = Array.isArray(rows) ? rows[0] : rows;
      return sendJson(res, 201, { post: rowToPost(created) });
    }

    // 删除自己的动态
    if (req.method === "POST" && path === "/delete") {
      const body = await readJsonBody(req);
      const postId = toInt(body.postId, 0);
      const ownerId = String(body.ownerId || "").trim().slice(0, 128);
      if (!postId || !ownerId) return sendJson(res, 400, { error: "postId and ownerId required" });

      const existing = await rest("GET", "circles_posts", `id=eq.${postId}&select=id,owner_id`);
      const row = Array.isArray(existing) ? existing[0] : existing;
      if (!row) return sendJson(res, 404, { error: "post not found" });
      if (row.owner_id !== ownerId) return sendJson(res, 403, { error: "not your post" });

      // 清理点赞与评论，再删帖子
      await rest("DELETE", "circles_likes", `post_id=eq.${postId}`);
      await rest("DELETE", "circles_comments", `post_id=eq.${postId}`);
      await rest("DELETE", "circles_posts", `id=eq.${postId}`);
      return sendJson(res, 200, { postId, deleted: true });
    }

    // 点赞 / 取消点赞
    if (req.method === "POST" && path === "/like") {
      const body = await readJsonBody(req);
      const postId = toInt(body.postId, 0);
      const ownerId = String(body.ownerId || "").trim().slice(0, 128);
      const like = !!body.like;
      if (!postId || !ownerId) return sendJson(res, 400, { error: "postId and ownerId required" });

      // 确认帖子存在
      const existing = await rest("GET", "circles_posts", `id=eq.${postId}&select=id`);
      if (Array.isArray(existing) && existing.length === 0) {
        return sendJson(res, 404, { error: "post not found" });
      }

      if (like) {
        // 先查是否已点赞，未点赞才插入（幂等）
        const already = await rest(
          "GET",
          "circles_likes",
          `post_id=eq.${postId}&owner_id=eq.${encodeURIComponent(ownerId)}&select=id`,
        );
        if (!(Array.isArray(already) && already.length > 0)) {
          await rest(
            "POST",
            "circles_likes",
            "select=id",
            { post_id: postId, owner_id: ownerId },
            "return=minimal",
          );
        }
      } else {
        await rest("DELETE", "circles_likes", `post_id=eq.${postId}&owner_id=eq.${encodeURIComponent(ownerId)}`);
      }

      // 重算 like_count
      const cnt = await rest(
        "GET",
        "circles_likes",
        `post_id=eq.${postId}&select=id`,
      );
      const likeCount = Array.isArray(cnt) ? cnt.length : 0;
      await rest(
        "PATCH",
        "circles_posts",
        `id=eq.${postId}`,
        { like_count: likeCount },
        "return=minimal",
      );
      return sendJson(res, 200, { postId, liked: like, likeCount });
    }

    // 上传图片（返回公开 URL 与 key）
    if (req.method === "POST" && path === "/upload") {
      const body = await readJsonBody(req);
      const base64 = String(body.base64 || "");
      const mime = String(body.mime || "image/jpeg");
      const name = String(body.name || "");
      if (!base64) return sendJson(res, 400, { error: "base64 required" });
      const result = await uploadImage(base64, mime, name);
      return sendJson(res, 200, result);
    }

    return sendJson(res, 404, { error: "Not Found" });
  } catch (e) {
    return sendJson(res, 500, { error: e.message || "internal error" });
  }
});

server.listen(9000);
