import { createServer } from "node:http";
import { generateKeyPairSync, sign } from "node:crypto";
import { readFile } from "node:fs/promises";
import { resolve, sep } from "node:path";

const { privateKey, publicKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
const jwk = { ...publicKey.export({ format: "jwk" }), kid: "sri-care-demo", use: "sig", alg: "RS256" };
const issuer = process.env.SRI_ISSUER || "urn:sri-care:accounts";
const audience = process.env.SRI_AUDIENCE || "sri-care-api";
const billing = process.env.BILLING_URL || "http://billing:8080";
const secret = process.env.SRI_SHARED_SECRET || "local-callback-secret-change-outside-demo";
const portal = process.env.PORTAL_URL || "http://localhost:8080";
const root = resolve("dist");
const demoCustomers = ["CUST-001", "CUST-002"];
const permittedApi = /^\/api\/(bills|payments)(\/|$)/;
const cookie = "sri_demo_customer";

function token(subject) {
  const encode = (part) => Buffer.from(JSON.stringify(part)).toString("base64url");
  const now = Math.floor(Date.now() / 1000);
  const input = encode({ alg: "RS256", kid: jwk.kid }) + "." +
    encode({ iss: issuer, aud: audience, sub: subject, iat: now, exp: now + 60 });
  return input + "." + sign("sha256", Buffer.from(input), privateKey).toString("base64url");
}

function send(res, status, body = "", type = "application/json") {
  res.writeHead(status, { "Content-Type": type, "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff" });
  res.end(body);
}

async function body(req) {
  const chunks = [];
  let size = 0;
  for await (const chunk of req) {
    size += chunk.length;
    if (size > 16384) throw new Error("Request too large");
    chunks.push(chunk);
  }
  return Buffer.concat(chunks);
}

async function proxy(req, res, url, headers) {
  const payload = req.method === "POST" ? await body(req) : undefined;
  const response = await fetch(billing + url, {
    method: req.method, headers: { "Content-Type": "application/json", ...headers },
    body: payload, signal: AbortSignal.timeout(7000)
  });
  send(res, response.status, await response.text());
}

function login(res, next) {
  const escaped = next.replaceAll("&", "&amp;").replaceAll('"', "&quot;").replaceAll("<", "&lt;");
  const buttons = demoCustomers.map((customer) =>
    `<button name="customer" value="${customer}">Continue as ${customer}</button>`).join("");
  send(res, 200, `<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
    <title>Sri-Care demo account</title><style>body{font:17px system-ui;background:#f5f9f7;color:#172e2a;max-width:35rem;margin:12vh auto;padding:1rem}button{display:block;margin:1rem 0;padding:.8rem 1rem;background:#07594a;color:white;border:0;border-radius:.4rem}</style>
    <main><h1>Sri-Care demo account</h1><p>Choose a synthetic customer to open the billing demo.</p>
    <form method="post" action="/demo/login"><input type="hidden" name="next" value="${escaped}">${buttons}</form></main></html>`, "text/html; charset=utf-8");
}

const safeReturn = (path) => /^\/bills(?:\/|[?]|$)/.test(path ?? "") ? path : "/bills";

createServer(async (req, res) => {
  try {
    const url = new URL(req.url, portal);
    const path = url.pathname;
    if (req.method === "GET" && path === "/internal/jwks") return send(res, 200, JSON.stringify({ keys: [jwk] }));
    if (req.method === "GET" && path === "/demo/login") return login(res, safeReturn(url.searchParams.get("next")));
    if (req.method === "POST" && req.headers.origin && req.headers.origin !== portal) return send(res, 403);
    if (req.method === "POST" && path === "/demo/login") {
      const form = new URLSearchParams((await body(req)).toString());
      const customer = form.get("customer");
      if (!demoCustomers.includes(customer)) return send(res, 400);
      res.writeHead(303, { Location: safeReturn(form.get("next")),
        "Set-Cookie": `${cookie}=${customer}; HttpOnly; SameSite=Lax; Path=/api; Max-Age=3600` });
      return res.end();
    }
    if (req.method === "POST" && path === "/demo/bill-runs") {
      if (req.headers["x-sri-secret"] !== secret) return send(res, 403);
      return await proxy(req, res, "/internal/demo/bill-runs", { "X-Sri-Secret": secret });
    }
    if (permittedApi.test(path) && ["GET", "POST"].includes(req.method)) {
      const customer = req.headers.cookie?.split(";").map((value) => value.trim())
        .find((value) => value.startsWith(cookie + "="))?.slice(cookie.length + 1);
      if (!demoCustomers.includes(customer)) return send(res, 401, '{"message":"Sign in to view your bills"}');
      return await proxy(req, res, path + url.search, { Authorization: "Bearer " + token(customer) });
    }
    if (req.method === "GET" && path.startsWith("/assets/")) {
      const file = resolve(root, "." + path);
      if (!file.startsWith(root + sep)) return send(res, 404);
      const type = path.endsWith(".css") ? "text/css" : "application/javascript";
      return send(res, 200, await readFile(file), type);
    }
    if (req.method === "GET" && (path === "/" || safeReturn(path) === path && path.startsWith("/bills"))) {
      return send(res, 200, await readFile(resolve(root, "index.html")), "text/html; charset=utf-8");
    }
    return send(res, 404);
  } catch (error) {
    if (error.code === "ENOENT") return send(res, 404);
    return send(res, 503, JSON.stringify({ message: "Demo service unavailable" }));
  }
}).listen(8080, "0.0.0.0");
