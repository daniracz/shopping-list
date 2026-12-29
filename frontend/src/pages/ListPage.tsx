import { type FormEvent, useCallback, useEffect, useRef, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { ApiError, errorMessage, isNoAccess } from '../api/client.ts'
import { clearDone, deleteItem, deleteList, getList, type Item, type ListDetail, saveItem, saveList } from '../api/lists.ts'
import { type LiveStatus, watchList } from '../api/live.ts'
import { useSession } from '../auth/useSession.ts'
import { Icon } from '../components/Icon.tsx'
import { Menu } from '../components/Menu.tsx'
import { EmptyState, ErrorBanner, SkeletonGroup } from '../components/States.tsx'
import { formatDateTime, formatDay } from '../format.ts'

export default function ListPage() {
  const { listId = '' } = useParams()
  const navigate = useNavigate()
  const myId = useSession()?.user.id ?? ''
  const [list, setList] = useState<ListDetail>()
  const [loadFailure, setLoadFailure] = useState<unknown>()
  const [error, setError] = useState<string>()
  const [name, setName] = useState('')
  const [quantity, setQuantity] = useState('')
  const [editingId, setEditingId] = useState<string>()
  const [justTickedId, setJustTickedId] = useState<string>()
  const [renaming, setRenaming] = useState(false)
  const [draftName, setDraftName] = useState('')
  const [liveStatus, setLiveStatus] = useState<LiveStatus>('connecting')
  const nameInput = useRef<HTMLInputElement>(null)
  // Deletes are final, so a save that arrives late (socket echo or slow response) must not revive the item.
  const deletedIds = useRef(new Set<string>())
  const deletingList = useRef(false)

  const load = useCallback(
    () =>
      getList(listId).then(setList, setLoadFailure),
    [listId],
  )

  useEffect(() => {
    void load()
  }, [load])

  const retry = () => {
    setLoadFailure(undefined)
    void load()
  }

  // Other members' changes arrive over the socket and are merged in place.
  useEffect(
    () =>
      watchList(listId, {
        onEvent: (event) => {
          switch (event.type) {
            case 'item.saved':
              if (!deletedIds.current.has(event.item.id)) setList((l) => mergeItem(l, event.item, true))
              break
            case 'item.deleted':
              deletedIds.current.add(event.itemId)
              setList((l) => l && { ...l, items: l.items.filter((i) => i.id !== event.itemId) })
              break
            case 'items.cleared':
              void load()
              break
            case 'list.renamed':
              setList((l) => l && { ...l, name: event.name })
              break
            case 'list.deleted':
              if (deletingList.current) break // we deleted it ourselves and are about to navigate away
              setList(undefined)
              setLoadFailure(new ApiError(404, 'List deleted'))
              break
          }
        },
        onSync: () => void load(),
        onStatus: setLiveStatus,
        onNoAccess: () => {
          setList(undefined)
          setLoadFailure(new ApiError(404, 'No access'))
        },
      }),
    [listId, load],
  )

  // Changes are applied locally first and saved in the background; on failure we show the
  // error and resync from the server.
  const fail = (e: unknown) => {
    setError(errorMessage(e))
    void load()
  }

  const putLocal = (item: Item, fromServer = false) => {
    if (fromServer && deletedIds.current.has(item.id)) return
    setList((l) => mergeItem(l, item, fromServer))
  }

  async function save(item: Item) {
    setError(undefined)
    putLocal(item)
    try {
      putLocal(await saveItem(item), true)
    } catch (e) {
      fail(e)
    }
  }

  function onAdd(event: FormEvent) {
    event.preventDefault()
    const trimmed = name.trim()
    if (!trimmed) return
    const now = new Date().toISOString()
    void save({
      id: crypto.randomUUID(),
      listId,
      name: trimmed,
      quantity: quantity.trim() || null,
      note: null,
      done: false,
      addedBy: myId,
      addedByName: 'you',
      doneBy: null,
      version: 0,
      createdAt: now,
      updatedAt: now,
    })
    // Fast entry: clear and keep focus so the next item can be typed straight away.
    setName('')
    setQuantity('')
    nameInput.current?.focus()
  }

  const onToggle = (item: Item) => {
    setJustTickedId(item.done ? undefined : item.id)
    void save({ ...item, done: !item.done, doneBy: item.done ? null : myId, updatedAt: new Date().toISOString() })
  }

  function onDelete(item: Item) {
    setEditingId(undefined)
    deletedIds.current.add(item.id)
    setList((l) => l && { ...l, items: l.items.filter((i) => i.id !== item.id) })
    deleteItem(listId, item.id).catch(fail)
  }

  function onClearDone() {
    setList((l) => l && { ...l, items: l.items.filter((i) => !i.done) })
    clearDone(listId).catch(fail)
  }

  function startRename() {
    if (!list) return
    setDraftName(list.name)
    setRenaming(true)
  }

  async function onRename(event: FormEvent) {
    event.preventDefault()
    if (!list) return
    const newName = draftName.trim()
    setRenaming(false)
    if (!newName || newName === list.name) return
    try {
      const saved = await saveList(list.householdId, list.id, newName)
      setList((l) => l && { ...l, name: saved.name })
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  async function onDeleteList() {
    if (!list || !confirm(`Delete "${list.name}" and all its items?`)) return
    deletingList.current = true
    try {
      await deleteList(list.householdId, list.id)
      navigate(`/households/${list.householdId}`, { replace: true })
    } catch (e) {
      deletingList.current = false
      setError(errorMessage(e))
    }
  }

  if (!list) {
    return (
      <div className="page">
        <div className="page-head">
          <Link className="back" to="/">
            <Icon name="chevronLeft" size={18} />
            Households
          </Link>
        </div>
        {loadFailure === undefined && <SkeletonGroup rows={5} />}
        {loadFailure !== undefined &&
          (isNoAccess(loadFailure) ? (
            <EmptyState icon="basket" title="This list isn't available">
              <p>It may have been deleted, or you're no longer in its household.</p>
              <Link to="/">Back to your households</Link>
            </EmptyState>
          ) : (
            <ErrorBanner message={errorMessage(loadFailure)} onRetry={retry} />
          ))}
      </div>
    )
  }

  const open = list.items.filter((i) => !i.done).sort((a, b) => a.createdAt.localeCompare(b.createdAt))
  const bought = list.items.filter((i) => i.done).sort((a, b) => b.updatedAt.localeCompare(a.updatedAt))
  const total = open.length + bought.length
  const typed = name.trim().toLowerCase()
  const duplicate = typed ? open.find((i) => i.name.trim().toLowerCase() === typed) : undefined

  const renderItem = (item: Item) =>
    item.id === editingId ? (
      <ItemEditor
        key={item.id}
        item={item}
        onSave={(changed) => {
          setEditingId(undefined)
          void save({ ...changed, updatedAt: new Date().toISOString() })
        }}
        onCancel={() => setEditingId(undefined)}
        onDelete={() => onDelete(item)}
      />
    ) : (
      <ItemRow
        key={item.id}
        item={item}
        // Your own items need no attribution; other people's do, so you know who to ask.
        addedBy={item.addedBy === myId ? undefined : item.addedByName}
        justTicked={item.id === justTickedId}
        onToggle={() => onToggle(item)}
        onEdit={() => setEditingId(item.id)}
      />
    )

  return (
    <div className="page">
      <div className="page-head">
        <Link className="back" to={`/households/${list.householdId}`}>
          <Icon name="chevronLeft" size={18} />
          {list.householdName}
        </Link>
        <div className="title-row">
          {renaming ? (
            <form className="rename-form" onSubmit={(e) => void onRename(e)}>
              <label className="visually-hidden" htmlFor="list-rename">
                List name
              </label>
              <input
                id="list-rename"
                maxLength={100}
                value={draftName}
                onChange={(e) => setDraftName(e.target.value)}
                onKeyDown={(e) => e.key === 'Escape' && setRenaming(false)}
                autoFocus
              />
              <button type="button" className="ghost small" onClick={() => setRenaming(false)}>
                Cancel
              </button>
              <button type="submit" className="small" disabled={!draftName.trim()}>
                Save
              </button>
            </form>
          ) : (
            <>
              <h2>{list.name}</h2>
              <Menu
                label="List actions"
                items={[
                  { label: 'Rename list', icon: 'pencil', onSelect: startRename },
                  { label: 'Delete list', icon: 'trash', onSelect: () => void onDeleteList(), danger: true },
                ]}
              />
            </>
          )}
        </div>
        <span className="meta">
          Created{' '}
          <time dateTime={list.createdAt} title={formatDateTime(list.createdAt)}>
            {formatDay(list.createdAt).replace(/^(Today|Yesterday)$/, (day) => day.toLowerCase())}
          </time>
        </span>
        {total > 0 && (
          <div className="progress-wrap">
            <span className="progress-label" id="list-progress">
              {open.length === 0 ? (
                <strong>All {total} bought</strong>
              ) : (
                <>
                  <strong>{open.length}</strong> to buy · {bought.length} of {total} bought
                </>
              )}
            </span>
            <div
              className="progress"
              role="progressbar"
              aria-labelledby="list-progress"
              aria-valuemin={0}
              aria-valuemax={total}
              aria-valuenow={bought.length}
            >
              <div className="progress-fill" style={{ width: `${(bought.length / total) * 100}%` }} />
            </div>
          </div>
        )}
        {liveStatus === 'reconnecting' && (
          <p className="live-status" role="status">
            Reconnecting — others' changes will appear when you're back online
          </p>
        )}
      </div>

      <form className="composer" onSubmit={onAdd}>
        <div className="composer-field">
          <label className="visually-hidden" htmlFor="item-name">
            Item
          </label>
          <input
            id="item-name"
            ref={nameInput}
            placeholder="Add an item"
            maxLength={200}
            autoComplete="off"
            enterKeyHint="done"
            value={name}
            onChange={(e) => setName(e.target.value)}
          />
          <label className="visually-hidden" htmlFor="item-quantity">
            Quantity
          </label>
          <input
            id="item-quantity"
            className="qty-input"
            placeholder="Qty"
            maxLength={50}
            autoComplete="off"
            value={quantity}
            onChange={(e) => setQuantity(e.target.value)}
          />
          <button type="submit" disabled={!name.trim()} aria-label="Add item">
            <Icon name="plus" />
          </button>
        </div>
        {duplicate && (
          <p className="hint" role="status">
            <Icon name="alert" size={16} />
            <span>
              “{duplicate.name}”{duplicate.quantity && ` (${duplicate.quantity})`} is already on the list.
            </span>
          </p>
        )}
        {error && <ErrorBanner message={error} />}
      </form>

      {total === 0 && (
        <EmptyState icon="basket" title="Nothing on this list yet">
          <p>Type the first item above and press Enter — the field stays ready for the next one.</p>
        </EmptyState>
      )}
      {open.length > 0 && <ul className="group item-list">{open.map(renderItem)}</ul>}
      {open.length === 0 && bought.length > 0 && (
        <EmptyState icon="check" title="Everything's in the basket">
          <p>Clear the bought items to start fresh, or add more above.</p>
        </EmptyState>
      )}

      {bought.length > 0 && (
        <section className="section" aria-labelledby="bought-heading">
          <h3 className="section-label" id="bought-heading">
            Bought · {bought.length}
            <button className="ghost small" onClick={onClearDone}>
              Clear bought
            </button>
          </h3>
          <ul className="group item-list done">{bought.map(renderItem)}</ul>
        </section>
      )}
    </div>
  )
}

/** Inserts or replaces an item; a server copy older than the one we already have is ignored. */
function mergeItem(list: ListDetail | undefined, item: Item, fromServer: boolean): ListDetail | undefined {
  if (!list) return list
  const current = list.items.find((i) => i.id === item.id)
  if (fromServer && current && current.version > item.version) return list
  const items = current ? list.items.map((i) => (i.id === item.id ? item : i)) : [...list.items, item]
  return { ...list, items }
}

interface ItemRowProps {
  item: Item
  addedBy: string | undefined
  justTicked: boolean
  onToggle: () => void
  onEdit: () => void
}

function ItemRow({ item, addedBy, justTicked, onToggle, onEdit }: ItemRowProps) {
  return (
    <li className={justTicked ? 'item-row just-ticked' : 'item-row'}>
      <label className="tick">
        <input
          type="checkbox"
          checked={item.done}
          onChange={onToggle}
          aria-label={item.done ? `Mark ${item.name} as not bought` : `Mark ${item.name} as bought`}
        />
        <span className="tick-box" aria-hidden="true">
          <Icon name="check" size={16} />
        </span>
      </label>
      <button className="item-main" onClick={onEdit} aria-label={`Edit ${item.name}`}>
        <span className="item-name">
          {item.name}
          {item.quantity && <span className="qty">{item.quantity}</span>}
        </span>
        {item.note && <span className="meta">{item.note}</span>}
        {addedBy && <span className="meta">Added by {addedBy}</span>}
      </button>
    </li>
  )
}

interface ItemEditorProps {
  item: Item
  onSave: (item: Item) => void
  onCancel: () => void
  onDelete: () => void
}

function ItemEditor({ item, onSave, onCancel, onDelete }: ItemEditorProps) {
  const [name, setName] = useState(item.name)
  const [quantity, setQuantity] = useState(item.quantity ?? '')
  const [note, setNote] = useState(item.note ?? '')

  function onSubmit(event: FormEvent) {
    event.preventDefault()
    if (!name.trim()) return
    onSave({ ...item, name: name.trim(), quantity: quantity.trim() || null, note: note.trim() || null })
  }

  return (
    <li className="item-editor">
      <form onSubmit={onSubmit} onKeyDown={(e) => e.key === 'Escape' && onCancel()}>
        <div className="editor-fields">
          <input aria-label="Item name" maxLength={200} value={name} onChange={(e) => setName(e.target.value)} autoFocus />
          <input
            aria-label="Quantity"
            className="qty-input"
            placeholder="Qty"
            maxLength={50}
            value={quantity}
            onChange={(e) => setQuantity(e.target.value)}
          />
        </div>
        <input aria-label="Note" placeholder="Note (optional)" maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />
        <div className="editor-actions">
          <button type="button" className="danger small" onClick={onDelete}>
            <Icon name="trash" size={16} />
            Delete
          </button>
          <span>
            <button type="button" className="ghost small" onClick={onCancel}>
              Cancel
            </button>
            <button type="submit" className="small" disabled={!name.trim()}>
              Save
            </button>
          </span>
        </div>
      </form>
    </li>
  )
}
