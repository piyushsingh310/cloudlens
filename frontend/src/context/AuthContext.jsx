import { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react';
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
  const sessionEpochRef = useRef(0);
  const inFlightSavedRef = useRef(null);

  const resetSavedState = useCallback(() => {
    inFlightSavedRef.current = null;
    setSavedMediaIds(new Set());
    setSavedMediaItems([]);
  }, []);

  const refreshSavedMedia = useCallback(async () => {
    if (inFlightSavedRef.current) {
      return inFlightSavedRef.current;
    }
    const requestEpoch = sessionEpochRef.current;
    const promise = (async () => {
      try {
        const items = await api.get('/api/saved');
        if (requestEpoch !== sessionEpochRef.current) {
          return [];
        }
        const mapped = Array.isArray(items) ? items.map(mapMediaToViewItem) : [];
        setSavedMediaItems(mapped);
        setSavedMediaIds(new Set(mapped.map((item) => item.id)));
        return mapped;
      } catch {
        return [];
      } finally {
        if (requestEpoch === sessionEpochRef.current) {
          inFlightSavedRef.current = null;
        }
      }
    })();

    inFlightSavedRef.current = promise;
    return promise;
  }, []);

  useEffect(() => {
    setUnauthorizedHandler(() => {
      sessionEpochRef.current += 1;
      setUser(null);
      resetSavedState();
    });
    return () => setUnauthorizedHandler(null);
  }, [resetSavedState]);

  useEffect(() => {
    if (user?.role !== 'CUSTOMER') {
      return undefined;
    }
    const requestEpoch = sessionEpochRef.current;
    let cancelled = false;
    (async () => {
      try {
        const items = await api.get('/api/saved');
        if (cancelled || requestEpoch !== sessionEpochRef.current) {
          return;
        }
        const mapped = Array.isArray(items) ? items.map(mapMediaToViewItem) : [];
        setSavedMediaItems(mapped);
        setSavedMediaIds(new Set(mapped.map((item) => item.id)));
      } catch {
        // Handled cleanly; 401 handler clears stale sessions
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
    sessionEpochRef.current += 1;
    resetSavedState();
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

  const sendSignupOtp = async (email) => {
    return api.post(
      '/api/auth/signup/send-otp',
      { email },
      { skipAuth: true }
    );
  };

  const verifySignupOtp = async (email, otp) => {
    return api.post(
      '/api/auth/signup/verify-otp',
      { email, otp },
      { skipAuth: true }
    );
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
    sessionEpochRef.current += 1;
    clearAuthStorage();
    setUser(null);
    resetSavedState();
  };

  const activeSavedIds = user?.role === 'CUSTOMER' ? savedMediaIds : EMPTY_SAVED_SET;
  const activeSavedItems = user?.role === 'CUSTOMER' ? savedMediaItems : [];

  const toggleSavedMedia = async (mediaOrId, shareToken = null) => {
    if (!user || user.role !== 'CUSTOMER') {
      return;
    }
    const isObj = mediaOrId && typeof mediaOrId === 'object';
    const mediaId = isObj ? mediaOrId.id : mediaOrId;
    const requestEpoch = sessionEpochRef.current;

    const isCurrentlySaved = savedMediaIds.has(mediaId);
    if (isCurrentlySaved) {
      await api.delete(`/api/saved/${mediaId}`);
      if (requestEpoch !== sessionEpochRef.current) {
        return;
      }
      setSavedMediaIds((prev) => {
        const next = new Set(prev);
        next.delete(mediaId);
        return next;
      });
      setSavedMediaItems((prev) => prev.filter((item) => item.id !== mediaId));
    } else {
      const query = shareToken ? `?shareToken=${encodeURIComponent(shareToken)}` : '';
      await api.post(`/api/saved/${mediaId}${query}`);
      if (requestEpoch !== sessionEpochRef.current) {
        return;
      }
      setSavedMediaIds((prev) => {
        const next = new Set(prev);
        next.add(mediaId);
        return next;
      });
      if (isObj) {
        const mapped = mapMediaToViewItem(mediaOrId);
        setSavedMediaItems((prev) => [mapped, ...prev.filter((item) => item.id !== mediaId)]);
      } else {
        await refreshSavedMedia();
      }
    }
  };

  const isMediaSaved = (mediaId) => activeSavedIds.has(mediaId);

  return (
    <AuthContext.Provider value={{
      user,
      login,
      sendSignupOtp,
      verifySignupOtp,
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
