import { useContext } from 'react';
import { ColorSchemeContext } from '@/context/ColorSchemeContext';

export function useColorScheme() {
  const context = useContext(ColorSchemeContext);
  if (!context) throw new Error('useColorScheme must be used inside <ColorSchemeProvider>');
  return context;
}
