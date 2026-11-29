# Hướng dẫn tích hợp Frontend: Authentication (HttpOnly Refresh Cookie) & Realtime Notifications (WebSocket STOMP)

Tài liệu này mô tả hợp đồng tích hợp giữa Frontend và Omnibid Backend (vì repository này chỉ chứa Backend).

---

## 1. Authentication Flow (Access Token in Memory + Refresh Token in HttpOnly Cookie)

### Nguyên tắc bảo mật cho Frontend
- **Không** lưu `accessToken` hay `refreshToken` trong `localStorage` hoặc `sessionStorage`.
- Giữ `accessToken` trong biến memory (ví dụ Zustand/Redux/React Context/module state).
- Mọi request tới `/api/v1/auth/login`, `/api/v1/auth/refresh`, `/api/v1/auth/logout` phải bật `credentials: 'include'` (Fetch) hoặc `withCredentials: true` (Axios).

### Endpoints

| Method | Path | Auth | Mô tả |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/auth/login` | Public | Trả `{ success: true, data: { accessToken, tokenType, expiresIn, expiresAt, role, user } }` và set cookie `omnibid_refresh_token` (`HttpOnly`, `Path=/api/v1/auth`). |
| `POST` | `/api/v1/auth/refresh` | Cookie | Đọc `omnibid_refresh_token`, kiểm tra `Origin`/`Referer`, xoay vòng refresh token mới vào `Set-Cookie`, trả `LoginResponse` mới. |
| `POST` | `/api/v1/auth/logout` | Bearer | Tăng `token_version`, thu hồi mọi refresh token của user, xóa cookie (`Max-Age=0`). |

### Single-flight Refresh Interceptor (Axios / Fetch)

Khi nhiều request đồng thời nhận `401 UNAUTHORIZED`, chỉ gọi `/api/v1/auth/refresh` **một lần duy nhất** và để các request khác chờ chung promise:

```ts
let accessToken: string | null = null;
let refreshPromise: Promise<string | null> | null = null;

export function setAccessToken(token: string | null) {
  accessToken = token;
}

async function refreshAccessToken(): Promise<string | null> {
  if (!refreshPromise) {
    refreshPromise = fetch(`${API_BASE}/api/v1/auth/refresh`, {
      method: 'POST',
      credentials: 'include',
      headers: { 'X-Requested-With': 'XMLHttpRequest' },
    })
      .then(async (res) => {
        if (!res.ok) {
          accessToken = null;
          return null;
        }
        const body = await res.json();
        accessToken = body.data?.accessToken ?? null;
        return accessToken;
      })
      .finally(() => {
        refreshPromise = null;
      });
  }
  return refreshPromise;
}

export async function apiFetch(path: string, init: RequestInit = {}, retried = false): Promise<Response> {
  const headers = new Headers(init.headers);
  if (accessToken) {
    headers.set('Authorization', `Bearer ${accessToken}`);
  }
  const res = await fetch(`${API_BASE}${path}`, {
    ...init,
    headers,
    credentials: 'include',
  });

  if (res.status === 401 && !retried && !path.startsWith('/api/v1/auth/')) {
    const newToken = await refreshAccessToken();
    if (newToken) {
      return apiFetch(path, init, true);
    }
    // Session expired -> redirect to login
  }
  return res;
}
```

---

## 2. Realtime Notifications (WebSocket + STOMP)

### Cấu hình kết nối
- **URL:** `ws://<host>:8080/ws` (hoặc `wss://...` trên HTTPS)
- **Protocol:** STOMP over native WebSocket (`@stomp/stompjs`)
- **STOMP `CONNECT` header:** `Authorization: Bearer <accessToken>`
- **User Notification Destination:** `/user/queue/notifications`
- **Auction Room Topic:** `/topic/auctions/{auctionId}`

### Payload của `/user/queue/notifications`

Giống hệt `NotificationResponse` từ `GET /api/v1/notifications`:

```json
{
  "id": 42,
  "type": "OUTBID",
  "title": "Bạn vừa bị vượt giá",
  "content": "Phiên đấu giá #10 đã có mức giá cao hơn: 520.000 ₫.",
  "refType": "AUCTION",
  "refId": 10,
  "isRead": false,
  "createdAt": "2026-11-29T12:00:00+07:00"
}
```

Các giá trị `type`: `OUTBID`, `AUCTION_RESULT`, `AUCTION_CANCELLED`, `ORDER_UPDATE`, `REPORT_RESOLVED`.

### Ví dụ tích hợp `@stomp/stompjs`

```ts
import { Client } from '@stomp/stompjs';

export function createNotificationClient(getAccessToken: () => string | null, onNotification: (n: any) => void) {
  const client = new Client({
    brokerURL: WS_URL, // e.g. ws://localhost:8080/ws
    reconnectDelay: 5000,
    beforeConnect: () => {
      const token = getAccessToken();
      client.connectHeaders = token ? { Authorization: `Bearer ${token}` } : {};
    },
    onConnect: () => {
      client.subscribe('/user/queue/notifications', (frame) => {
        const notification = JSON.parse(frame.body);
        onNotification(notification);
      });
    },
    onStompError: (frame) => {
      console.error('STOMP error:', frame.headers['message']);
    },
  });

  client.activate();
  return () => client.deactivate(); // Call on logout or unmount
}
```

### Đồng bộ trạng thái khi Reconnect / Offline
1. Khi user đăng nhập hoặc kết nối lại thành công, gọi `GET /api/v1/notifications?page=0&size=10` để đồng bộ các thông báo phát sinh lúc offline.
2. Khi nhận message từ `/user/queue/notifications`, deduplicate theo `notification.id`, prepend vào danh sách và tăng `unreadCount`.
3. Khi user bấm đọc thông báo, gọi `POST /api/v1/notifications/{id}/read`.
4. Khi logout, gọi `client.deactivate()` để đóng kết nối và hủy subscription.
