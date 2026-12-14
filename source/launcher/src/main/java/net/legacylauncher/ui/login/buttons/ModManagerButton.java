package net.legacylauncher.ui.login.buttons;

import net.legacylauncher.ui.block.Blockable;
import net.legacylauncher.ui.images.Images;
import net.legacylauncher.ui.loc.LocalizableButton;
import net.legacylauncher.ui.login.LoginForm;

public class ModManagerButton extends LocalizableButton implements Blockable {

    ModManagerButton(LoginForm loginForm) {
        setToolTipText("loginform.button.settings.mods");
        setIcon(Images.getIcon48("modmanager"));
        addActionListener(e -> loginForm.pane.openModManager());
    }

    public void block(Object reason) {
        if (reason.equals("auth") || reason.equals("launch")) {
            setEnabled(false);
        }
    }

    public void unblock(Object reason) {
        setEnabled(true);
    }
}
