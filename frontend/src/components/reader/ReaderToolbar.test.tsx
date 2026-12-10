import { describe, it, expect, vi } from "vitest";
import { render, screen, fireEvent } from "../../../test/utils/render";
import { ReaderToolbar, type ReaderToolbarProps } from "./ReaderToolbar";

function renderToolbar(overrides: Partial<ReaderToolbarProps> = {}) {
  const props: ReaderToolbarProps = {
    page: 1,
    pageCount: 10,
    onPageChange: vi.fn(),
    zoom: 1,
    onZoomIn: vi.fn(),
    onZoomOut: vi.fn(),
    canZoomIn: true,
    canZoomOut: true,
    viewMode: "width",
    onViewModeChange: vi.fn(),
    downloadUrl: "/api/v1/artifacts/art-1/content",
    downloadFilename: "doc.pdf",
    ...overrides,
  };
  const utils = render(<ReaderToolbar {...props} />);
  return { ...utils, props };
}

describe("ReaderToolbar", () => {
  it("renders the toolbar with zoom level and page total", () => {
    renderToolbar({ page: 2, pageCount: 10, zoom: 1.5 });

    expect(screen.getByRole("toolbar", { name: "PDF reader controls" })).toBeInTheDocument();
    expect(screen.getByTestId("reader-zoom-level")).toHaveTextContent("150%");
    expect(screen.getByTestId("reader-page-total")).toHaveTextContent("of 10");
    expect(screen.getByTestId("reader-page-input")).toHaveValue(2);
  });

  it("shows '?' for the total until the page count is known", () => {
    renderToolbar({ pageCount: 0 });

    expect(screen.getByTestId("reader-page-total")).toHaveTextContent("of ?");
  });

  it("disables previous on the first page and next on the last page", () => {
    renderToolbar({ page: 1, pageCount: 10 });
    expect(screen.getByTestId("reader-prev")).toBeDisabled();
    expect(screen.getByTestId("reader-next")).toBeEnabled();
  });

  it("disables next on the last page", () => {
    renderToolbar({ page: 10, pageCount: 10 });
    expect(screen.getByTestId("reader-next")).toBeDisabled();
  });

  it("steps the page through the controlled page state", () => {
    const onPageChange = vi.fn();
    renderToolbar({ page: 4, pageCount: 10, onPageChange });

    fireEvent.click(screen.getByTestId("reader-next"));
    expect(onPageChange).toHaveBeenLastCalledWith(5);

    fireEvent.click(screen.getByTestId("reader-prev"));
    expect(onPageChange).toHaveBeenLastCalledWith(3);
  });

  it("jumps to a typed page number", () => {
    const onPageChange = vi.fn();
    renderToolbar({ page: 1, pageCount: 10, onPageChange });

    fireEvent.change(screen.getByTestId("reader-page-input"), { target: { value: "5" } });
    expect(onPageChange).toHaveBeenCalledWith(5);
  });

  it("submits the current page on Enter", () => {
    const onPageChange = vi.fn();
    renderToolbar({ page: 3, pageCount: 10, onPageChange });

    fireEvent.keyDown(screen.getByTestId("reader-page-input"), { key: "Enter" });
    expect(onPageChange).toHaveBeenCalledWith(3);
  });

  it("ignores invalid page input values", () => {
    const onPageChange = vi.fn();
    renderToolbar({ page: 1, pageCount: 10, onPageChange });

    fireEvent.change(screen.getByTestId("reader-page-input"), { target: { value: "0" } });
    expect(onPageChange).not.toHaveBeenCalled();

    fireEvent.change(screen.getByTestId("reader-page-input"), { target: { value: "99" } });
    expect(onPageChange).not.toHaveBeenCalled();

    fireEvent.change(screen.getByTestId("reader-page-input"), { target: { value: "" } });
    expect(onPageChange).not.toHaveBeenCalled();
  });

  it("invokes zoom and fit callbacks", () => {
    const onZoomIn = vi.fn();
    const onZoomOut = vi.fn();
    const onViewModeChange = vi.fn();
    renderToolbar({ onZoomIn, onZoomOut, onViewModeChange });

    fireEvent.click(screen.getByTestId("reader-zoom-in"));
    expect(onZoomIn).toHaveBeenCalledTimes(1);

    fireEvent.click(screen.getByTestId("reader-zoom-out"));
    expect(onZoomOut).toHaveBeenCalledTimes(1);

    fireEvent.click(screen.getByTestId("reader-fit-width"));
    expect(onViewModeChange).toHaveBeenLastCalledWith("width");

    fireEvent.click(screen.getByTestId("reader-fit-page"));
    expect(onViewModeChange).toHaveBeenLastCalledWith("page");
  });

  it("disables zoom buttons at the viewer's bounds", () => {
    renderToolbar({ canZoomIn: false, canZoomOut: false });

    expect(screen.getByTestId("reader-zoom-in")).toBeDisabled();
    expect(screen.getByTestId("reader-zoom-out")).toBeDisabled();
  });

  it("exposes the download link with the artifact url and filename", () => {
    renderToolbar({ downloadUrl: "/api/v1/artifacts/art-9/content", downloadFilename: "paper.pdf" });

    const download = screen.getByTestId("reader-download") as HTMLAnchorElement;
    expect(download).toHaveAttribute("href", "/api/v1/artifacts/art-9/content");
    expect(download).toHaveAttribute("download", "paper.pdf");
  });

  it("marks only the active fit mode as pressed", () => {
    renderToolbar({ viewMode: "page" });

    expect(screen.getByTestId("reader-fit-page")).toHaveAttribute("aria-pressed", "true");
    expect(screen.getByTestId("reader-fit-width")).toHaveAttribute("aria-pressed", "false");
  });

  it("renders viewer-scoped controls passed as children", () => {
    render(
      <ReaderToolbar
        page={1}
        pageCount={10}
        onPageChange={vi.fn()}
        zoom={1}
        onZoomIn={vi.fn()}
        onZoomOut={vi.fn()}
        canZoomIn
        canZoomOut
        viewMode="width"
        onViewModeChange={vi.fn()}
        downloadUrl="/api/v1/artifacts/art-1/content"
        downloadFilename="doc.pdf"
      >
        <span data-testid="viewer-control">search</span>
      </ReaderToolbar>,
    );

    expect(screen.getByTestId("viewer-control")).toBeInTheDocument();
  });

  it("renders rotate/fullscreen controls when the viewer provides them as children", () => {
    renderToolbar({
      children: (
        <>
          <div data-testid="cph-rotate" />
          <div data-testid="cph-fullscreen" />
        </>
      ),
    });

    expect(screen.getByTestId("cph-rotate")).toBeInTheDocument();
    expect(screen.getByTestId("cph-fullscreen")).toBeInTheDocument();
  });
});
