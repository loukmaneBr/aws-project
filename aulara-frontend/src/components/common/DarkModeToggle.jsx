import { Moon, Sun } from 'lucide-react';
import { IconButton } from '@/components/ui/Button';
import { useColorScheme } from '@/hooks/useColorScheme';
import { useI18n } from '@/hooks/useI18n';

/**
 * Sun / moon button that flips between light and dark mode. The label names the action, so it needs no
 * aria-pressed. (Settings → Appearance also offers "follow my device".)
 */
export function DarkModeToggle({ className }) {
  const { t } = useI18n();
  const { isDark, toggle } = useColorScheme();
  return (
    <IconButton
      label={isDark ? t('scheme.toLight', 'Switch to light mode') : t('scheme.toDark', 'Switch to dark mode')}
      icon={isDark ? Sun : Moon}
      onClick={toggle}
      className={className}
    />
  );
}
