import { createContext, useContext, useState } from 'react';

const AuthContext = createContext();

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  
  // Local development state for saved images
  const [savedMediaIds, setSavedMediaIds] = useState(new Set());

  // Mock login - strictly frontend UI state
  const login = (email, password) => {
    // Determine mock role based on email for testing (no real backend yet)
    const role = email.includes('partner') ? 'PARTNER' : 'CUSTOMER';
    
    setUser({
      id: 'mock-user-123',
      name: email.split('@')[0],
      email,
      role
    });
  };

  const signup = (name, email, password, role) => {
    setUser({
      id: 'mock-user-123',
      name,
      email,
      role
    });
  };

  const logout = () => {
    setUser(null);
    setSavedMediaIds(new Set());
  };

  const toggleSavedMedia = (mediaId) => {
    setSavedMediaIds(prev => {
      const next = new Set(prev);
      if (next.has(mediaId)) {
        next.delete(mediaId);
      } else {
        next.add(mediaId);
      }
      return next;
    });
  };

  const isMediaSaved = (mediaId) => savedMediaIds.has(mediaId);

  return (
    <AuthContext.Provider value={{
      user,
      login,
      signup,
      logout,
      savedMediaIds,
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
