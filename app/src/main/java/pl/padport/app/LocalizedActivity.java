package pl.padport.app;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import java.util.Locale;

/** Private Arabic build: the whole app UI runs in Arabic, regardless of the system language. */
abstract class LocalizedActivity extends Activity {
    @Override protected void attachBaseContext(Context base){
        Locale arabic=new Locale("ar");
        Locale.setDefault(arabic);
        Configuration configuration=new Configuration(base.getResources().getConfiguration());
        configuration.setLocale(arabic);
        configuration.setLayoutDirection(arabic);
        super.attachBaseContext(base.createConfigurationContext(configuration));
    }
    /** Every screen honours the display preferences from the settings tab. */
    @Override protected void onCreate(android.os.Bundle state){
        super.onCreate(state);
        DisplayOptions.apply(this);
    }
}
