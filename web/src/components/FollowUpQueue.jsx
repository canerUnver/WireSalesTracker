import { useState } from 'react';
import { t } from '../i18n/tr.js';
import FollowUpSheet from './FollowUpSheet.jsx';
import { Sheet } from './Sheet.jsx';
import { Button } from './ui.jsx';

/**
 * "Sıradaki" flow of Bugün (spec 4.3, Q81): works through a snapshot of a group, from the clicked item to the end (max 10).
 * After a save the sheet stays open on the next item with "✓ {customer} kaydedildi."; "Atla" moves on without saving,
 * "Bitir" closes. After the last item a small "Bu gruptaki işler bitti." sheet offers "Listeye dön".
 * The lists refetch after every save (invalidateQuoteData in FollowUpSheet), so the counts are right at the end.
 * @param {{items: {id: string, name: string}[], mode?: 'followUp', initialOutcome?: string, onClose: () => void, onDone: (detail: object, message: string) => void}} props
 */
export default function FollowUpQueue({ items, initialOutcome = '', onClose, onDone }) {
  const [pos, setPos] = useState(0);
  const [savedName, setSavedName] = useState('');
  const total = items.length;

  if (pos >= total) {
    return (
      <Sheet title={t.queue.done} onClose={onClose} footer={<Button variant="primary" onClick={onClose}>{t.queue.back}</Button>}>
        {savedName && <div className="queue-saved" role="status">{t.queue.saved(savedName)}</div>}
        <p>{t.queue.done}</p>
      </Sheet>
    );
  }
  const item = items[pos];
  return (
    <FollowUpSheet
      key={item.id}
      quoteId={item.id}
      initialOutcome={initialOutcome}
      queue={{ k: pos + 1, total, savedName, onSkip: () => { setSavedName(''); setPos(pos + 1); }, onFinish: onClose }}
      onClose={onClose}
      onDone={(detail, msg) => {
        onDone(detail, msg);
        setSavedName(item.name);
        setPos(pos + 1);
      }}
    />
  );
}
