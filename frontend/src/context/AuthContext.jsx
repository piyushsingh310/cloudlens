import { createContext, useCallback, useContext, useEffect, useState } from 'react';
import {
  api,
  TOKEN_STORAGE_KEY,
  USER_STORAGE_KEY,
  getAuthToken,
  clearAuthStorage,
  setUnauthorizedHandler,
} from '../services/api';
import { mapMediaToViewItem } from '../utils/mediaUtils';

const AuthContext = createContext();
const EMPTY_SAVED_SET = new Set();

function loadStoredUser() {
  try {
    const token = getAuthToken();
    const rawUser = sessionStorage.getItem(USER_STORAGE_KEY);
    if (!token || !rawUser) {
      clearAuthStorage();
      return null;
    }
    const parsed = JSON.parse(rawUser);
    if (!parsed || typeof parsed !== 'object' || !parsed.role) {
      clearAuthStorage();
      return null;
    }
    return parsed;
  } catch {
    clearAuthStorage();
    return null;
  }
}

function mapAuthResponseToUser(authResponse) {
  return {
    id: authResponse.userId,
    name: authResponse.name,
    email: authResponse.email,
    role: authResponse.role,
    authProvider: authResponse.authProvider,
  };
}

export function AuthProvider({ children }) {
  const [user, setUser] = useState(loadStoredUser);
  const [savedMediaIds, setSavedMediaIds] = useState(new Set());
  const [savedMediaItems, setSavedMediaItems] = useState([]);

  const refreshSavedMedia = useCallback(async () => {
    try {
      const items = await api.get('/api/saved');
      const mapped = Array.isArray(items) ? items.map(mapMediaToViewItem) : [];
      setSavedMediaItems(mapped);
      setSavedMediaIds(new Set(mapped.map((item) => item.id)));
    } catch {
      // Keep current state on transient fetch error; 401 handler clears session if expired.
    }
  }, []);

  useEffect(() => {
    setUnauthorizedHandler(() => {
      setUser(null);
      setSavedMediaIds(new Set());
      setSavedMediaItems([]);
    });
    return () => setUnauthorizedHandler(null);
  }, []);

  useEffect(() => {
    if (user?.role !== 'CUSTOMER') {
      return undefined;
    }
    let cancelled = false;
    (async () => {
      try {
        const items = await api.get('/api/saved');
        if (cancelled) return;
        const mapped = Array.isArray(items) ? items.map(mapMediaToViewItem) : [];
        setSavedMediaItems(mapped);
        setSavedMediaIds(new Set(mapped.map((item) => item.id)));
      } catch {
        // Ignore transient failure
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [user?.id, user?.role]);

  const persistSession = (authResponse) => {
    if (!authResponse?.token) {
      throw new Error('Authentication response did not include a token.');
    }
    const userData = mapAuthResponseToUser(authResponse);
    sessionStorage.setItem(TOKEN_STORAGE_KEY, authResponse.token);
    sessionStorage.setItem(USER_STORAGE_KEY, JSON.stringify(userData));
    setUser(userData);
    return userData;
  };

  const login = async (email, password) => {
    const response = await api.post(
      '/api/auth/login',
      { email, password },
      { skipAuth: true }
    );
    return persistSession(response);
  };

  const signup = async (name, email, password, role) => {
    const response = await api.post(
      '/api/auth/signup',
      { name, email, password, role },
      { skipAuth: true }
    );
    return persistSession(response);
  };

  const googleLogin = async (idToken) => {
    const response = await api.post(
      '/api/auth/google',
      { idToken },
      { skipAuth: true }
    );
    return persistSession(response);
  };

  const logout = () => {
    clearAuthStorage();
    setUser(null);
    setSavedMediaIds(new Set());
    setSavedMediaItems([]);
  };

  const activeSavedIds = user?.role === 'CUSTOMER' ? savedMediaIds : EMPTY_SAVED_SET;
  const activeSavedItems = user?.role === 'CUSTOMER' ? savedMediaItems : [];

  const toggleSavedMedia = async (mediaId, shareToken = null) => {
    if (!user || user.role !== 'CUSTOMER') {
      return;
    }
    const isCurrentlySaved = savedMediaIds.has(mediaId);
    if (isCurrentlySaved) {
      await api.delete(`/api/saved/${mediaId}`);
      setSavedMediaIds((prev) => {
        const next = new Set(prev);
        next.delete(mediaId);
        return next;
      });
      setSavedMediaItems((prev) => prev.filter((item) => item.id !== mediaId));
    } else {
      const query = shareToken ? `?shareToken=${encodeURIComponent(shareToken)}` : '';
      await api.post(`/api/saved/${mediaId}${query}`);
      setSavedMediaIds((prev) => {
        const next = new Set(prev);
        next.add(mediaId);
        return next;
      });
      await refreshSavedMedia();
    }
  };

  const isMediaSaved = (mediaId) => activeSavedIds.has(mediaId);

  return (
    <AuthContext.Provider value={{
      user,
      login,
      signup,
      googleLogin,
      logout,
      savedMediaIds: activeSavedIds,
      savedMediaItems: activeSavedItems,
      refreshSavedMedia,
      toggleSavedMedia,
      isMediaSaved
    }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return context;
}
