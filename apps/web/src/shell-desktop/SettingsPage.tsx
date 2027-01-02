/* Settings (DESIGN 7.13), groups in order: Units; Bars and plates;
 * Check-ins; Coach; Appearance. */

import { useQala } from "../store/qalaStore.tsx";
import { Group, GroupRow, PlateChips, ScalePicker } from "../shared/ui.tsx";

export function SettingsPage() {
  const { settings: s, updateSettings: u } = useQala();
  return (
    <div>
      <Group label="Units">
        <GroupRow>
          <span>Weight</span>
          <span className="kbd-hint">lb</span>
        </GroupRow>
        <GroupRow>
          <span>Distance and pace</span>
          <span className="kbd-hint">mi · min/mi</span>
        </GroupRow>
      </Group>
      <Group label="Bars and plates">
        <GroupRow>
          <span>Default bar</span>
          <span className="kbd-hint">{s.defaultBar} lb</span>
        </GroupRow>
        <GroupRow>
          <span>EZ bar</span>
          <span className="kbd-hint">{s.ezBar} lb</span>
        </GroupRow>
        <GroupRow>
          <span>Collars</span>
          <span className="kbd-hint">{s.collarWeight} lb</span>
        </GroupRow>
        <GroupRow>
          <span>Plate colors</span>
          <PlateChips
            plates={s.plates.map((p) => p.weight)}
            inventory={s.plates}
            size={26}
          />
        </GroupRow>
      </Group>
      <Group label="Check-ins">
        <GroupRow>
          <span>Daily sleep/stress 1-7</span>
          <span className="kbd-hint">off by default</span>
        </GroupRow>
      </Group>
      <Group label="Coach">
        <GroupRow>
          <span>Status</span>
          <span className="kbd-hint">{s.coach.status}</span>
        </GroupRow>
        <GroupRow>
          <span>Limits</span>
          <span className="kbd-hint">{s.coach.limits}</span>
        </GroupRow>
      </Group>
      <Group label="Appearance">
        <div className="group-row stacked">
          <span>Theme</span>
          <ScalePicker
            label="Theme"
            options={[
              { value: "light", label: "Light" },
              { value: "dark", label: "Dark" },
              { value: "system", label: "System" },
            ]}
            value={s.theme}
            onPick={(t) => u((p) => ({ ...p, theme: t }))}
          />
        </div>
        <div className="group-row stacked">
          <span>Title font</span>
          <ScalePicker
            label="Title font"
            options={[
              { value: "qalaTest", label: "Qala Test" },
              { value: "faustina", label: "Faustina" },
            ]}
            value={s.titleFont}
            onPick={(f) => u((p) => ({ ...p, titleFont: f }))}
          />
          <span className="title font-sample">Lower A · 245 × 4</span>
        </div>
      </Group>
    </div>
  );
}
