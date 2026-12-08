const rawBaseUrl = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080';

export const API_BASE_URL = rawBaseUrl.replace(/\/+$/, '');
export const TOKEN_STORAGE_KEY = 'cloudlens_token';
export const USER_STORAGE_KEY = 'cloudlens_user';

let unauthorizedHandler = null;

export function setUnauthorizedHandler(handler) {
  unauthorizedHandler = typeof handler === 'function' ? handler : null;
}

export function clearAuthStorage() {
  try {
    sessionStorage.removeItem(TOKEN_STORAGE_KEY);
    sessionStorage.removeItem(USER_STORAGE_KEY);
  } catch {
    // Ignore storage access errors
  }
}

export class ApiError extends Error {
  constructor(message, status, data = null) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.data = data;
  }
}

export function getAuthToken() {
  try {
    const token = sessionStorage.getItem(TOKEN_STORAGE_KEY);
    if (typeof token === 'string' && token.trim().length > 0) {
      return token.trim();
    }
    return null;
  } catch {
    return null;
  }
}

function buildUrl(endpoint) {
  const normalizedPath = endpoint.startsWith('/') ? endpoint : `/${endpoint}`;
  return `${API_BASE_URL}${normalizedPath}`;
}

async function parseResponseBody(response) {
  if (response.status === 204) {
    return null;
  }

  const text = await response.text();
  if (!text) {
    return null;
  }

  const contentType = response.headers.get('content-type') || '';
  if (contentType.includes('application/json')) {
    try {
      return JSON.parse(text);
    } catch {
      return { message: text };
    }
  }

  try {
    return JSON.parse(text);
  } catch {
    return text;
  }
}

export async function apiRequest(endpoint, options = {}) {
  const {
    method = 'GET',
    body,
    headers = {},
    skipAuth = false,
    ...restOptions
  } = options;

  const requestHeaders = {
    Accept: 'application/json',
    ...headers,
  };

  const authHeaderEntry = Object.entries(requestHeaders).find(
    ([key]) => key.toLowerCase() === 'authorization'
  );
  const hasAuthHeader = Boolean(authHeaderEntry);
  let sentAuthToken = false;

  if (!skipAuth) {
    const token = getAuthToken();
    if (token && !hasAuthHeader) {
      requestHeaders.Authorization = `Bearer ${token}`;
      sentAuthToken = true;
    } else if (hasAuthHeader) {
      const headerValue = authHeaderEntry[1];
      sentAuthToken = typeof headerValue === 'string' && headerValue.trim().length > 0;
    }
  }

  let serializedBody = body;
  const isFormData = typeof FormData !== 'undefined' && body instanceof FormData;

  if (body !== undefined && body !== null && !isFormData && typeof body !== 'string') {
    if (!requestHeaders['Content-Type']) {
      requestHeaders['Content-Type'] = 'application/json';
    }
    serializedBody = JSON.stringify(body);
  }

  let response;
  try {
    response = await fetch(buildUrl(endpoint), {
      method,
      headers: requestHeaders,
      body: serializedBody,
      ...restOptions,
    });
  } catch (err) {
    throw new ApiError(
      err?.message || 'Unable to connect to the server. Please check your network connection.',
      0,
      null
    );
  }

  const data = await parseResponseBody(response);

  if (!response.ok) {
    if (response.status === 401 && sentAuthToken) {
      clearAuthStorage();
      if (unauthorizedHandler) {
        unauthorizedHandler();
      }
    }

    const errorMessage =
      (data && typeof data === 'object' && (data.message || data.error)) ||
      (typeof data === 'string' && data.trim()) ||
      `Request failed with status ${response.status}`;

    throw new ApiError(errorMessage, response.status, data);
  }

  return data;
}

export const api = {
  get: (endpoint, options) => apiRequest(endpoint, { ...options, method: 'GET' }),
  post: (endpoint, body, options) => apiRequest(endpoint, { ...options, method: 'POST', body }),
  put: (endpoint, body, options) => apiRequest(endpoint, { ...options, method: 'PUT', body }),
  patch: (endpoint, body, options) => apiRequest(endpoint, { ...options, method: 'PATCH', body }),
  delete: (endpoint, options) => apiRequest(endpoint, { ...options, method: 'DELETE' }),
};

export default api;
