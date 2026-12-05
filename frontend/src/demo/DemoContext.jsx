import { createContext, useContext, useState } from 'react';
import * as demoData from './demoData';

const DemoContext = createContext();

export function DemoProvider({ children }) {
  const [currentRole, setCurrentRole] = useState('PARTNER'); // PARTNER, CUSTOMER

  return (
    <DemoContext.Provider value={{
      currentRole,
      setCurrentRole,
      ...demoData
    }}>
      {children}
    </DemoContext.Provider>
  );
}

export function useDemo() {
  const context = useContext(DemoContext);
  if (!context) {
    throw new Error('useDemo must be used within a DemoProvider');
  }
  return context;
}
