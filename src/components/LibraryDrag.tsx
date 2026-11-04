import { useEffect, useRef, useState, type ReactNode } from "react";
import { DndContext, DragOverlay, MouseSensor, TouchSensor, pointerWithin, useDndContext, useDraggable, useDroppable, useSensor, useSensors, type CollisionDetection, type DragEndEvent, type Modifier } from "@dnd-kit/core";
import { FileVideo, FolderInput, Play } from "lucide-react";
import type { Video } from "../types";
import { formatTime } from "../utils";

export interface FolderDestination { folderId: string | null; name: string }

const visibleFolderCollision: CollisionDetection = options => {
  const point = options.pointerCoordinates;
  if (!point) return [];
  // Scrolled folder rows can be hidden behind the sticky path toolbar.
  const hit = document.elementFromPoint(point.x, point.y);
  return pointerWithin({
    ...options,
    droppableContainers: options.droppableContainers.filter(item => hit && item.node.current?.contains(hit)),
  });
};

const liftPreview: Modifier = ({ activatorEvent, activeNodeRect, transform, windowRect }) => {
  const point = activatorEvent && "touches" in activatorEvent ? (activatorEvent as TouchEvent).touches[0]
    : activatorEvent && "clientX" in activatorEvent ? activatorEvent as MouseEvent : null;
  if (!point || !activeNodeRect || !windowRect) return transform;
  const x = point.clientX + transform.x;
  const y = point.clientY + transform.y;
  return {
    ...transform,
    x: Math.max(8, Math.min(x - 112, windowRect.width - 232)) - activeNodeRect.left,
    y: Math.max(8, Math.min(y < 96 ? y + 24 : y - 88, windowRect.height - 72)) - activeNodeRect.top,
  };
};

export function LibraryDragArea({ children, disabled, scope, onMove }: {
  children: ReactNode; disabled: boolean; scope: string;
  onMove: (video: Video, destination: FolderDestination) => Promise<void>;
}) {
  const [video, setVideo] = useState<Video | null>(null);
  const pending = useRef(false);
  const sensors = useSensors(
    useSensor(TouchSensor, { activationConstraint: { delay: 450, tolerance: 10 } }),
    useSensor(MouseSensor, { activationConstraint: { distance: 8 } }),
  );
  const cancel = () => {
    if (pending.current) document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", code: "Escape", bubbles: true }));
  };
  useEffect(() => {
    const back = (event: Event) => {
      if (!pending.current || event.defaultPrevented) return;
      event.preventDefault(); event.stopImmediatePropagation(); cancel();
    };
    const hidden = () => { if (document.hidden) cancel(); };
    const multiTouch = (event: TouchEvent) => { if (event.touches.length > 1) cancel(); };
    window.addEventListener("classcue-back", back);
    window.addEventListener("blur", cancel);
    window.addEventListener("pagehide", cancel);
    document.addEventListener("touchstart", multiTouch, true);
    document.addEventListener("visibilitychange", hidden);
    return () => {
      cancel();
      window.removeEventListener("classcue-back", back);
      window.removeEventListener("blur", cancel);
      window.removeEventListener("pagehide", cancel);
      document.removeEventListener("touchstart", multiTouch, true);
      document.removeEventListener("visibilitychange", hidden);
    };
  }, []);
  useEffect(() => { cancel(); }, [scope, disabled]);
  const end = ({ active, over }: DragEndEvent) => {
    pending.current = false; setVideo(null);
    const item = active.data.current?.video as Video | undefined;
    const target = over?.data.current;
    if (!disabled && item && target?.kind === "folder" && item.folderId !== target.folderId) {
      void onMove(item, { folderId: target.folderId, name: target.name });
    }
  };
  return <DndContext sensors={sensors} collisionDetection={visibleFolderCollision}
    autoScroll={{ acceleration: 8, threshold: { x: .1, y: .18 } }}
    onDragPending={() => { pending.current = true; }}
    onDragAbort={() => { pending.current = false; }}
    onDragStart={event => { pending.current = true; setVideo(event.active.data.current?.video ?? null); }}
    onDragCancel={() => { pending.current = false; setVideo(null); }}
    onDragEnd={end}
    accessibility={{
      screenReaderInstructions: { draggable: "按 Enter 打开视频。移动视频也可在更多操作中选择移到分组。" },
      announcements: {
        onDragStart: ({ active }) => `已提起${active.data.current?.video.name ?? "视频"}`,
        onDragOver: ({ over }) => over ? `目标：${over.data.current?.name}` : "当前没有目标分组",
        onDragEnd: ({ over }) => over ? `正在移到${over.data.current?.name}` : "已取消移动",
        onDragCancel: () => "已取消移动",
      },
    }}>
    <div className={video ? "library-drag-area is-dragging" : "library-drag-area"}>{children}</div>
    <DragOverlay dropAnimation={null} modifiers={[liftPreview]} zIndex={80} style={{ pointerEvents: "none", width: 224 }}>
      {video && <div className="video-drag-preview" aria-hidden="true">
        <div className="video-drag-image">{video.thumbnailUrl ? <img src={video.thumbnailUrl} alt="" draggable={false} /> : <FileVideo size={40} />}</div>
        <div><FolderInput size={20} /><span>{video.name}</span></div>
      </div>}
    </DragOverlay>
  </DndContext>;
}

export function FolderDropTarget({ folderId, name, disabled, breadcrumb = false, current = false, onOpen, children }: {
  folderId: string | null; name: string; disabled: boolean; breadcrumb?: boolean; current?: boolean;
  onOpen?: () => void; children: ReactNode;
}) {
  const { active } = useDndContext();
  const unavailable = disabled || !active || active.data.current?.video.folderId === folderId;
  const { setNodeRef, isOver } = useDroppable({
    id: `folder:${folderId ?? "root"}`, data: { kind: "folder", folderId, name }, disabled: unavailable,
  });
  const state = `${active && !unavailable ? " drop-available" : ""}${isOver && !unavailable ? " drop-over" : ""}`;
  return breadcrumb
    ? <button ref={setNodeRef} className={`folder-drop-path${state}`} aria-current={current ? "page" : undefined} disabled={disabled} onClick={onOpen}>{children}</button>
    : <div ref={setNodeRef} className={`folder-row${state}`}>{children}</div>;
}

export function DraggableVideo({ video, disabled, onOpen, children }: {
  video: Video; disabled: boolean; onOpen: () => void; children: ReactNode;
}) {
  const { setNodeRef, setActivatorNodeRef, listeners, attributes, isDragging } = useDraggable({
    id: `video:${video.id}`, data: { video }, disabled, attributes: { roleDescription: "视频" },
  });
  return <article ref={setNodeRef} className={`video-item${isDragging ? " video-is-dragging" : ""}`}>
    <button ref={setActivatorNodeRef} {...attributes} {...listeners} className="thumbnail-button video-drag-handle"
      aria-label={`打开 ${video.name}`} disabled={disabled} onClick={() => { if (!isDragging) onOpen(); }} onContextMenu={event => event.preventDefault()}>
      {video.thumbnailUrl ? <img src={video.thumbnailUrl} alt="" draggable={false} /> : <div className="thumbnail-empty"><FileVideo size={44} /></div>}
      <span className="thumbnail-duration">{formatTime(video.durationMs)}</span><span className="thumbnail-play"><Play size={26} /></span>
    </button>
    {children}
  </article>;
}
