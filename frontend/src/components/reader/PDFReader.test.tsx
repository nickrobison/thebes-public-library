import { describe, it, expect, vi, beforeEach } from "vitest";
import { render, screen, fireEvent } from "../../../test/utils/render";
import { PDFReader } from "./PDFReader";

// colophon-pdf's embedded PDF engine needs a real browser/pdfjs pipeline that
// jsdom cannot run. Stub the viewer with a context-backed double: the hooks
// throw unless rendered inside `CphPdfViewer`, mirroring colophon's real
// contract. That way this suite fails if the toolbar (and its provider-scoped
// controls) ever moves back outside the viewer — the bug class that shipped in
// the first migration pass.
vi.mock("@nickrobison/colophon-pdf", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@nickrobison/colophon-pdf")>();
  const React = await import("react");

  interface ViewerState {
    page: number;
    pageCount: number;
    goTo: (page: number) => void;
    zoom: number;
    zoomIn: () => void;
    zoomOut: () => void;
    canZoomIn: boolean;
    canZoomOut: boolean;
  }

  const ViewerContext = React.createContext<ViewerState | null>(null);

  function useViewer(): ViewerState {
    const value = React.useContext(ViewerContext);
    if (value === null) {
      throw new Error("colophon-pdf controls must be rendered inside <CphPdfViewer>.");
    }
    return value;
  }

  const CphPdfViewer = ({
    children,
    zoom: controlledZoom,
    onZoomChange,
    minZoom = 0.25,
    maxZoom = 4,
  }: {
    children?: React.ReactNode;
    zoom?: number;
    onZoomChange?: (zoom: number) => void;
    minZoom?: number;
    maxZoom?: number;
  }) => {
    const [internalZoom, setInternalZoom] = React.useState(1);
    const zoom = controlledZoom ?? internalZoom;
    const updateZoom = (next: number) => {
      if (controlledZoom === undefined) setInternalZoom(next);
      onZoomChange?.(next);
    };
    const [page, setPage] = React.useState(1);
    const value: ViewerState = {
      page,
      pageCount: 3,
      goTo: (next) => setPage(Math.min(Math.max(next, 1), 3)),
      zoom,
      zoomIn: () => updateZoom(zoom + 0.25),
      zoomOut: () => updateZoom(zoom - 0.25),
      canZoomIn: zoom < maxZoom,
      canZoomOut: zoom > minZoom,
    };
    return React.createElement(
      ViewerContext.Provider,
      { value },
      React.createElement("div", { "data-testid": "cph-viewer" }, children),
    );
  };

  const CphPdfStage = ({ layoutMode }: { layoutMode?: string }) => {
    useViewer();
    return React.createElement("div", {
      "data-testid": "cph-stage",
      "data-layout-mode": layoutMode ?? "single",
    });
  };

  const CphPdfSearch = () => {
    useViewer();
    return React.createElement("div", { "data-testid": "cph-search" });
  };

  const CphPdfToolGroup = () => {
    useViewer();
    return React.createElement("div", { "data-testid": "cph-tool-group" });
  };

  const CphPdfRotate = () => {
    useViewer();
    return React.createElement("div", { "data-testid": "cph-rotate-control" });
  };

  const CphPdfFullscreen = () => {
    useViewer();
    return React.createElement("div", { "data-testid": "cph-fullscreen-control" });
  };

  const usePdfPageState = () => {
    const { page, pageCount, goTo } = useViewer();
    return { page, pageCount, goTo, setPage: goTo };
  };

  const useCphPdfViewerPrefs = () => {
    const { zoom, zoomIn, zoomOut, canZoomIn, canZoomOut } = useViewer();
    return {
      zoom,
      zoomIn,
      zoomOut,
      canZoomIn,
      canZoomOut,
      minZoom: 0.25,
      maxZoom: 4,
      tool: null,
      setTool: () => undefined,
      density: "comfortable" as const,
      setDensity: () => undefined,
      theme: "light" as const,
      toggleTheme: () => undefined,
    };
  };

  return {
    ...actual,
    CphPdfViewer,
    CphPdfStage,
    CphPdfSearch,
    CphPdfToolGroup,
    CphPdfRotate,
    CphPdfFullscreen,
    usePdfPageState,
    useCphPdfViewerPrefs,
  };
});

describe("PDFReader", () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it("renders the reader chrome with the download url and filename", () => {
    render(<PDFReader documentId="doc-1" artifactId="art-1" downloadFilename="paper.pdf" />);

    expect(screen.getByTestId("pdf-page-container")).toBeInTheDocument();
    expect(screen.getByTestId("reader-download")).toHaveAttribute(
      "href",
      "/api/v1/artifacts/art-1/content",
    );
    expect(screen.getByTestId("reader-download")).toHaveAttribute("download", "paper.pdf");
    expect(screen.getByTestId("reader-zoom-level")).toHaveTextContent("100%");
    expect(screen.getByTestId("reader-page-input")).toHaveValue(1);
  });

  it("renders the toolbar and its provider-scoped controls inside the viewer", () => {
    render(<PDFReader documentId="doc-1" artifactId="art-1" />);

    const viewer = screen.getByTestId("cph-viewer");
    expect(viewer).toContainElement(screen.getByTestId("reader-page-input"));
    expect(viewer).toContainElement(screen.getByTestId("cph-stage"));
    expect(viewer).toContainElement(screen.getByTestId("cph-search"));
    expect(viewer).toContainElement(screen.getByTestId("cph-tool-group"));
  });

  it("drives page navigation through the viewer's page state", () => {
    render(<PDFReader documentId="doc-1" artifactId="art-1" />);

    expect(screen.getByTestId("reader-page-total")).toHaveTextContent("of 3");

    fireEvent.click(screen.getByTestId("reader-next"));
    expect(screen.getByTestId("reader-page-input")).toHaveValue(2);
    expect(screen.getByTestId("reader-prev")).toBeEnabled();

    fireEvent.click(screen.getByTestId("reader-prev"));
    expect(screen.getByTestId("reader-page-input")).toHaveValue(1);
  });

  it("drives zoom through the viewer's stage zoom", () => {
    render(<PDFReader documentId="doc-1" artifactId="art-1" />);

    fireEvent.click(screen.getByTestId("reader-zoom-in"));
    expect(screen.getByTestId("reader-zoom-level")).toHaveTextContent("125%");

    fireEvent.click(screen.getByTestId("reader-zoom-out"));
    expect(screen.getByTestId("reader-zoom-level")).toHaveTextContent("100%");
  });

  it("applies a persisted zoom and reports zoom changes", () => {
    const onZoomChange = vi.fn();
    render(<PDFReader documentId="doc-1" artifactId="art-1" zoom={1.5} onZoomChange={onZoomChange} />);

    expect(screen.getByTestId("reader-zoom-level")).toHaveTextContent("150%");
    fireEvent.click(screen.getByTestId("reader-zoom-in"));
    expect(onZoomChange).toHaveBeenCalledWith(1.75);
  });

  it("switches the stage layout from the fit presets", () => {
    render(<PDFReader documentId="doc-1" artifactId="art-1" />);

    expect(screen.getByTestId("cph-stage")).toHaveAttribute("data-layout-mode", "continuous");

    fireEvent.click(screen.getByTestId("reader-fit-page"));
    expect(screen.getByTestId("cph-stage")).toHaveAttribute("data-layout-mode", "single");

    fireEvent.click(screen.getByTestId("reader-fit-width"));
    expect(screen.getByTestId("cph-stage")).toHaveAttribute("data-layout-mode", "continuous");
  });

  it("renders the rotate and fullscreen controls inside the viewer", () => {
    render(<PDFReader documentId="doc-1" artifactId="art-1" />);

    const viewer = screen.getByTestId("cph-viewer");
    expect(viewer).toContainElement(screen.getByTestId("reader-rotate"));
    expect(viewer).toContainElement(screen.getByTestId("reader-fullscreen"));
    expect(screen.getByTestId("reader-rotate")).toContainElement(
      screen.getByTestId("cph-rotate-control"),
    );
    expect(screen.getByTestId("reader-fullscreen")).toContainElement(
      screen.getByTestId("cph-fullscreen-control"),
    );
  });
});
