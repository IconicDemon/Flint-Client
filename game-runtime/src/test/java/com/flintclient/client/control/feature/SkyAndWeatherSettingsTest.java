package com.flintclient.client.control.feature;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.flintclient.client.control.model.ModuleRegistry;
import com.flintclient.client.control.model.ModuleSettings;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.VisualMods.TimeChanger;
import com.flintclient.client.control.model.mods.VisualMods.WeatherChanger;
import org.junit.jupiter.api.Test;

/** Time Changer's and Weather Changer's settings are greyed out exactly when the chosen mode doesn't use them. */
class SkyAndWeatherSettingsTest {
	@Test
	void timeSettingsFollowTheSource() {
		ModuleState s = new ModuleState(ModuleRegistry.get(TimeChanger.ID));
		s.set(TimeChanger.MODE, 0);
		assertNull(ModuleSettings.inactiveReason(s, TimeChanger.HOUR));
		assertNotNull(ModuleSettings.inactiveReason(s, TimeChanger.SPEED));
		s.set(TimeChanger.MODE, 2);
		assertNotNull(ModuleSettings.inactiveReason(s, TimeChanger.HOUR));
		assertNull(ModuleSettings.inactiveReason(s, TimeChanger.SPEED));
		assertNull(ModuleSettings.inactiveReason(s, TimeChanger.MOON), "the moon applies to every source");
		assertNull(ModuleSettings.inactiveReason(s, TimeChanger.FORWARD_KEY));
	}

	@Test
	void weatherStrengthsFollowTheMode() {
		ModuleState s = new ModuleState(ModuleRegistry.get(WeatherChanger.ID));
		s.set(WeatherChanger.MODE, 1);
		assertNotNull(ModuleSettings.inactiveReason(s, WeatherChanger.RAIN), "clear: no rain to set");
		assertNotNull(ModuleSettings.inactiveReason(s, WeatherChanger.THUNDER));
		s.set(WeatherChanger.MODE, 2);
		assertNull(ModuleSettings.inactiveReason(s, WeatherChanger.RAIN));
		assertNotNull(ModuleSettings.inactiveReason(s, WeatherChanger.THUNDER));
		s.set(WeatherChanger.MODE, 3);
		assertNull(ModuleSettings.inactiveReason(s, WeatherChanger.RAIN));
		assertNull(ModuleSettings.inactiveReason(s, WeatherChanger.THUNDER));
		s.set(WeatherChanger.MODE, 4);
		assertNull(ModuleSettings.inactiveReason(s, WeatherChanger.RAIN), "snow: how heavy it falls");
		assertNotNull(ModuleSettings.inactiveReason(s, WeatherChanger.THUNDER));
	}
}
