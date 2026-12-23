// @vitest-environment jsdom
import "@testing-library/jest-dom/vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";
import { adminClient, type DraftAssistSettings } from "../api/adminClient";
import DraftAssistSettingsPage from "./DraftAssistSettingsPage";

const defaultSettings: DraftAssistSettings = {
  errorEnrichedPrefix: "enrichedData.lastError",
  aliasNamingPattern: "{vendor}-{scheme}",
  nodeIdNamingPattern: "task_{vendor}_{operationId}",
  systemOverlay: null,
  fewShotExamples: [],
  platformPrompt: "PLATFORM RULES JSON-only",
};

function renderPage() {
  return render(
    <MemoryRouter>
      <DraftAssistSettingsPage />
    </MemoryRouter>,
  );
}

describe("DraftAssistSettingsPage", () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it("loads settings, shows the prefix, and previews the platform prompt", async () => {
    vi.spyOn(adminClient, "getDraftAssistSettings").mockResolvedValue(
      defaultSettings,
    );

    renderPage();

    expect(
      await screen.findByDisplayValue("enrichedData.lastError"),
    ).toBeInTheDocument();
    expect(screen.getAllByText(/platform/i).length).toBeGreaterThan(0);
    expect(
      screen.getAllByText(/PLATFORM RULES JSON-only/).length,
    ).toBeGreaterThan(0);
  });

  it("saves edited overlay and prefix through putDraftAssistSettings", async () => {
    vi.spyOn(adminClient, "getDraftAssistSettings").mockResolvedValue(
      defaultSettings,
    );
    const putDraftAssistSettings = vi
      .spyOn(adminClient, "putDraftAssistSettings")
      .mockResolvedValue({
        ...defaultSettings,
        errorEnrichedPrefix: "enrichedData.error",
        systemOverlay: "Prefer snake_case IMF leaves",
      });

    renderPage();
    await screen.findByDisplayValue("enrichedData.lastError");

    fireEvent.change(screen.getByLabelText(/system overlay/i), {
      target: { value: "Prefer snake_case IMF leaves" },
    });
    fireEvent.change(screen.getByDisplayValue("enrichedData.lastError"), {
      target: { value: "enrichedData.error" },
    });
    fireEvent.click(screen.getByRole("button", { name: /save/i }));

    await waitFor(() => {
      expect(putDraftAssistSettings).toHaveBeenCalledWith(
        expect.objectContaining({
          errorEnrichedPrefix: "enrichedData.error",
          systemOverlay: "Prefer snake_case IMF leaves",
        }),
      );
    });

    const putBody = putDraftAssistSettings.mock.calls[0][0];
    expect(putBody).not.toHaveProperty("platformPrompt");
  });

  it("does not expose the platform prompt as an editable control", async () => {
    vi.spyOn(adminClient, "getDraftAssistSettings").mockResolvedValue(
      defaultSettings,
    );

    renderPage();
    await screen.findAllByText(/PLATFORM RULES JSON-only/);

    expect(screen.queryByDisplayValue("PLATFORM RULES JSON-only")).toBeNull();
  });

  it("keeps Save disabled until settings load and does not PUT the empty form", async () => {
    let resolveGet: (settings: DraftAssistSettings) => void = () => {};
    vi.spyOn(adminClient, "getDraftAssistSettings").mockImplementation(
      () =>
        new Promise((resolve) => {
          resolveGet = resolve;
        }),
    );
    const putDraftAssistSettings = vi.spyOn(adminClient, "putDraftAssistSettings");

    renderPage();

    const save = screen.getByRole("button", { name: /save/i });
    expect(save).toBeDisabled();
    fireEvent.click(save);
    expect(putDraftAssistSettings).not.toHaveBeenCalled();

    resolveGet(defaultSettings);
    await screen.findByDisplayValue("enrichedData.lastError");
    expect(screen.getByRole("button", { name: /save/i })).toBeEnabled();
  });

  it("keeps Save disabled after GET rejection and does not PUT", async () => {
    vi.spyOn(adminClient, "getDraftAssistSettings").mockRejectedValue(
      new Error("settings unavailable"),
    );
    const putDraftAssistSettings = vi.spyOn(adminClient, "putDraftAssistSettings");

    renderPage();

    expect(await screen.findByText("settings unavailable")).toBeInTheDocument();
    const save = screen.getByRole("button", { name: /save/i });
    expect(save).toBeDisabled();
    fireEvent.click(save);
    expect(putDraftAssistSettings).not.toHaveBeenCalled();
  });
});
