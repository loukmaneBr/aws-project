import { useRef, useState } from 'react';
import { ImagePlus, Trash2, Upload } from 'lucide-react';
import { platformConsoleApi } from '@/api/platformConsoleApi';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { ConfirmDialog } from '@/components/ui/Modal';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';

const ACCEPT = 'image/jpeg,image/png,image/webp';
const MAX_GALLERY = 8;

/**
 * A school's logo, cover and gallery (PA-08 for the platform operator, OW-02 for the owner). The server checks the real
 * file type (not the name), the size limits and the gallery cap — this only offers the controls and shows what it answers.
 * `media` says which API to call ({ upload(kind, file), remove(kind, file) }; the platform's, by school id, when omitted);
 * `locked` shows the images but withholds the controls (an admin the owner has barred from editing the branding).
 */
export function SchoolMediaSection({ organization, onChanged, media, locked = false }) {
  const { t } = useI18n();
  const source = media ?? {
    upload: (kind, file) => (kind === 'gallery' ? platformConsoleApi.addPhoto(organization.id, file) : kind === 'logo' ? platformConsoleApi.replaceLogo(organization.id, file) : platformConsoleApi.replaceCover(organization.id, file)),
    remove: (kind, file) => (kind === 'gallery' ? platformConsoleApi.removePhoto(organization.id, file) : kind === 'logo' ? platformConsoleApi.removeLogo(organization.id) : platformConsoleApi.removeCover(organization.id)),
  };
  const toast = useToast();
  const [busy, setBusy] = useState('');
  const [removing, setRemoving] = useState(null); // { kind, file? }
  const logoInput = useRef(null);
  const coverInput = useRef(null);
  const galleryInput = useRef(null);

  const upload = async (kind, file) => {
    if (!file) return;
    setBusy(kind);
    try {
      await source.upload(kind, file);
      toast.success(t('media.uploaded', 'Image saved.'));
      onChanged();
    } catch (error) {
      toast.error(t('media.uploadFailed', 'That image could not be saved.'), error.message);
    } finally {
      setBusy('');
    }
  };

  const confirmRemove = async () => {
    const target = removing;
    setRemoving(null);
    setBusy(target.kind);
    try {
      await source.remove(target.kind, target.file);
      toast.success(t('media.removed', 'Image removed.'));
      onChanged();
    } catch (error) {
      toast.error(t('media.removeFailed', 'That image could not be removed.'), error.message);
    } finally {
      setBusy('');
    }
  };

  const picker = (ref, kind) => (
    <input
      ref={ref}
      type="file"
      accept={ACCEPT}
      className="sr-only"
      tabIndex={-1}
      aria-hidden="true"
      onChange={(event) => {
        upload(kind, event.target.files?.[0]);
        event.target.value = '';
      }}
    />
  );

  const single = (kind, label, url, ref, shape) => (
    <div>
      <p className="mb-2 text-sm font-medium text-slate-700">{label}</p>
      <div className={`overflow-hidden rounded-lg border border-slate-200 bg-slate-50 ${shape}`}>
        {url ? <img src={url} alt="" className="h-full w-full object-cover" /> : <div className="grid h-full place-items-center text-slate-400"><ImagePlus className="h-8 w-8" aria-hidden="true" /></div>}
      </div>
      {!locked && (
        <div className="mt-3 flex flex-wrap gap-2">
          <Button size="sm" variant="outline" icon={Upload} loading={busy === kind} onClick={() => ref.current?.click()}>
            {url ? t('media.replace', 'Replace') : t('media.upload', 'Upload')}
          </Button>
          {url && (
            <Button size="sm" variant="ghost" icon={Trash2} onClick={() => setRemoving({ kind })} disabled={busy === kind}>
              {t('common.remove', 'Remove')}
            </Button>
          )}
        </div>
      )}
      {!locked && picker(ref, kind)}
    </div>
  );

  return (
    <Card>
      <CardHeader title={t('media.title', 'Logo, cover and photos')} description={locked ? t('media.locked', 'The owner has reserved the branding for themselves.') : t('media.hint', 'JPEG, PNG or WebP. The server checks the real file type and size.')} />
      <div className="grid gap-6 sm:grid-cols-2">
        {single('logo', t('media.logo', 'Logo'), organization.logoUrl, logoInput, 'h-32 w-32')}
        {single('cover', t('media.cover', 'Cover photo'), organization.coverUrl, coverInput, 'h-32 w-full max-w-xs')}
      </div>

      <div className="mt-8">
        <div className="mb-2 flex items-center justify-between gap-3">
          <p className="text-sm font-medium text-slate-700">{t('media.gallery', 'Gallery')}</p>
          {!locked && (
            <>
              <Button
                size="sm"
                variant="outline"
                icon={ImagePlus}
                loading={busy === 'gallery'}
                disabled={organization.gallery.length >= MAX_GALLERY}
                onClick={() => galleryInput.current?.click()}
              >
                {t('media.addPhoto', 'Add photo')}
              </Button>
              {picker(galleryInput, 'gallery')}
            </>
          )}
        </div>
        {organization.gallery.length === 0 ? (
          <p className="text-sm text-slate-500">{t('media.noPhotos', 'No photos yet.')}</p>
        ) : (
          <ul className="grid grid-cols-2 gap-3 sm:grid-cols-4">
            {organization.gallery.map((photo) => (
              <li key={photo.file} className="group relative overflow-hidden rounded-lg border border-slate-200">
                <img src={photo.url} alt="" className="aspect-[4/3] w-full object-cover" loading="lazy" />
                {!locked && (
                <button
                  type="button"
                  onClick={() => setRemoving({ kind: 'gallery', file: photo.file })}
                  aria-label={t('media.removePhoto', 'Remove this photo')}
                  className="absolute end-2 top-2 grid h-8 w-8 place-items-center rounded-full bg-white/90 text-danger-700 opacity-100 shadow transition hover:bg-white focus-visible:ring-2 focus-visible:ring-danger-500 sm:opacity-0 sm:group-hover:opacity-100 sm:focus-visible:opacity-100"
                >
                  <Trash2 className="h-4 w-4" aria-hidden="true" />
                </button>
                )}
              </li>
            ))}
          </ul>
        )}
        <p className="mt-2 text-xs text-slate-500">{t('media.galleryLimit', 'Up to {max} photos.', { max: MAX_GALLERY })}</p>
      </div>

      <ConfirmDialog
        open={Boolean(removing)}
        onClose={() => setRemoving(null)}
        onConfirm={confirmRemove}
        title={t('media.removeTitle', 'Remove this image?')}
        message={t('media.removeMessage', 'It disappears from the school’s public page straight away.')}
        confirmLabel={t('common.remove', 'Remove')}
      />
    </Card>
  );
}
