// Supabase Edge Function: yandex-auth
// Принимает токен Яндекс ID от приложения, проверяет его у Яндекса и возвращает
// код синхронизации избранного, привязанный к аккаунту. Если аккаунта ещё нет —
// привязывает текущий код телефона (или выдаёт новый).
//
// Деплой: Supabase → Edge Functions → Deploy new function → имя `yandex-auth`
// → вставить этот файл → Deploy. Verify JWT оставить включённым: клиент шлёт anon-ключ.
// SUPABASE_URL и SUPABASE_SERVICE_ROLE_KEY Edge Functions получают автоматически.
//
// Запрос:  POST { "yandex_token": "...", "current_sync_code": "ABCDE12345" }
// Ответ:   { "sync_code": "...", "existed": true|false, "name": "...", "avatar": "..." }

const SUPABASE_URL = Deno.env.get("SUPABASE_URL") ?? "";
const SERVICE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";

// Тот же алфавит, что в приложении и сайте: без похожих букв.
const ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const CODE_RE = /^[A-Z0-9]{10}$/;

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json; charset=utf-8" },
  });
}

function randomCode(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(10));
  return Array.from(bytes, (b) => ALPHABET[b % ALPHABET.length]).join("");
}

async function rest(path: string, init: RequestInit = {}): Promise<unknown> {
  const response = await fetch(`${SUPABASE_URL}/rest/v1/${path}`, {
    ...init,
    headers: {
      apikey: SERVICE_KEY,
      Authorization: `Bearer ${SERVICE_KEY}`,
      "content-type": "application/json",
      ...(init.headers ?? {}),
    },
  });
  const text = await response.text();
  if (!response.ok) {
    throw new Error(`rest ${response.status}: ${text.slice(0, 200)}`);
  }
  return text ? JSON.parse(text) : null;
}

Deno.serve(async (request) => {
  if (request.method !== "POST") {
    return json({ error: "method_not_allowed" }, 405);
  }
  if (!SUPABASE_URL || !SERVICE_KEY) {
    return json({ error: "server_not_configured" }, 500);
  }

  let body: Record<string, unknown>;
  try {
    body = await request.json();
  } catch {
    return json({ error: "bad_json" }, 400);
  }

  const token = String(body?.yandex_token ?? "").trim();
  const localCode = String(body?.current_sync_code ?? "").trim().toUpperCase();
  if (!token) return json({ error: "no_token" }, 400);

  // Проверка токена: единственный правильный адрес — login.yandex.ru/info.
  let info: Record<string, unknown>;
  try {
    const response = await fetch("https://login.yandex.ru/info?format=json", {
      headers: { Authorization: `OAuth ${token}` },
    });
    if (!response.ok) return json({ error: "yandex_rejected" }, 401);
    info = await response.json();
  } catch {
    return json({ error: "yandex_unreachable" }, 502);
  }

  const yandexId = info?.id != null ? String(info.id) : "";
  if (!yandexId) return json({ error: "no_id" }, 401);

  const name = String(info.display_name || info.real_name || info.login || "Пользователь")
    .trim()
    .slice(0, 40) || "Пользователь";
  const avatarId = info.default_avatar_id ? String(info.default_avatar_id) : "";
  const avatar = avatarId
    ? `https://avatars.yandex.net/get-yapic/${avatarId}/islands-200`
    : null;

  try {
    const rows = await rest(
      `ya_accounts?yandex_id=eq.${encodeURIComponent(yandexId)}&select=sync_code`,
    ) as Array<{ sync_code?: string }> | null;

    let code = rows?.[0]?.sync_code ?? "";
    const existed = CODE_RE.test(code);
    if (!existed) {
      code = CODE_RE.test(localCode) ? localCode : randomCode();
    }

    await rest("ya_accounts?on_conflict=yandex_id", {
      method: "POST",
      headers: { Prefer: "resolution=merge-duplicates,return=minimal" },
      body: JSON.stringify([{
        yandex_id: yandexId,
        sync_code: code,
        display_name: name,
        avatar_url: avatar,
        updated_at: new Date().toISOString(),
      }]),
    });

    return json({ sync_code: code, existed, name, avatar });
  } catch (error) {
    return json({ error: "database", detail: String(error).slice(0, 200) }, 500);
  }
});
