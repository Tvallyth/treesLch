package net.kdt.pojavlaunch.value;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;

import com.google.gson.JsonSyntaxException;
import com.treelaunch.zalith.feature.accounts.AccountType;
import com.treelaunch.zalith.feature.accounts.AccountsManager;
import com.treelaunch.zalith.feature.log.Logging;
import com.treelaunch.zalith.utils.path.PathManager;
import com.treelaunch.zalith.utils.skin.SkinFileDownloader;
import com.treelaunch.zalith.utils.stringutils.StringUtilsKt;

import net.kdt.pojavlaunch.Tools;

import org.apache.commons.io.FileUtils;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Keep
public class MinecraftAccount {
    public String accessToken = "0"; // access token
    public String clientToken = "0"; // clientID: refresh and invalidate
    public String profileId = "00000000-0000-0000-0000-000000000000"; // profile UUID, for obtaining skin
    public String username = "Steve";
    public String msaRefreshToken = "0";
    public String xuid;
    public String otherBaseUrl;
    public String otherAccount;
    public String otherPassword;
    public String accountType;
    /**
     * True when the user picked a custom skin for this account.
     * The skin chosen in the launcher must not be overwritten by the skin
     * downloaded from the account provider.
     */
    public boolean customSkin = false;
    private final String uniqueUUID;

    public MinecraftAccount() {
        this.uniqueUUID = UUID.randomUUID().toString().toLowerCase(Locale.ROOT);
    }

    private MinecraftAccount(String uniqueUUID) {
        this.uniqueUUID = uniqueUUID;
    }

    /**
     * Builds an offline copy of this account.
     *
     * The copy keeps the identity (username, profile UUID, custom skin) but drops the session
     * token, which is what an offline launch needs. Keeping the unique UUID is what allows the
     * launcher to find the skin that was applied to the original account.
     */
    public MinecraftAccount asOfflineCopy() {
        MinecraftAccount copy = new MinecraftAccount(this.uniqueUUID);
        copy.username = this.username;
        copy.profileId = this.profileId;
        copy.customSkin = this.customSkin;
        copy.accountType = AccountType.LOCAL.getType();
        copy.accessToken = "0";
        copy.clientToken = "0";
        copy.msaRefreshToken = "0";
        return copy;
    }

    public void updateMicrosoftSkin() {
        updateSkin("https://sessionserver.mojang.com");
    }

    public void updateOtherSkin() {
        updateSkin(StringUtilsKt.removeSuffix(otherBaseUrl, "/") + "/sessionserver/");
    }

    private void updateSkin(String url) {
        File skinFile = new File(PathManager.DIR_USER_SKIN, uniqueUUID + ".png");
        if (customSkin) {
            // The user picked a skin by hand, keep it instead of downloading the default one.
            Logging.i("SkinLoader", "Custom skin in use, skipping the skin download");
            return;
        }
        try {
            new SkinFileDownloader().yggdrasil(url, skinFile, profileId);
            Logging.i("SkinLoader", "Update skin success");
        } catch (Exception e) {
            Logging.i("SkinLoader", "Could not update skin\n" + Tools.printToString(e));
        }
    }

    public void save() throws IOException {
        Tools.write(PathManager.DIR_ACCOUNT_NEW + "/" + uniqueUUID, Tools.GLOBAL_GSON.toJson(this));
    }
    
    public static MinecraftAccount parse(String content) throws JsonSyntaxException {
        return Tools.GLOBAL_GSON.fromJson(content, MinecraftAccount.class);
    }

    public static MinecraftAccount loadFromProfileID(String profileID) {
        for (MinecraftAccount account : AccountsManager.INSTANCE.getAllAccounts()) {
            if (Objects.equals(account.profileId, profileID)) return account;
        }
        return null;
    }

    public static MinecraftAccount loadFromUniqueUUID(String uniqueUUID) {
        if(!accountExists(uniqueUUID)) return null;
        try {
            MinecraftAccount acc = parse(Tools.read(PathManager.DIR_ACCOUNT_NEW + "/" + uniqueUUID));
            if (acc == null) return null; /* truncated/empty JSON must not become an NPE on the UI thread */
            if (acc.accessToken == null) {
                acc.accessToken = "0";
            }
            if (acc.clientToken == null) {
                acc.clientToken = "0";
            }
            if (acc.profileId == null) {
                acc.profileId = "00000000-0000-0000-0000-000000000000";
            }
            if (acc.username == null) {
                acc.username = "0";
            }
            if (acc.msaRefreshToken == null) {
                acc.msaRefreshToken = "0";
            }
            return acc;
        } catch(IOException | JsonSyntaxException e) {
            Logging.e(MinecraftAccount.class.getName(), "Caught an exception while loading the profile",e);
            return null;
        }
    }

    private static boolean accountExists(String uniqueUUID) {
        return !uniqueUUID.isEmpty() && new File(PathManager.DIR_ACCOUNT_NEW + "/" + uniqueUUID).exists();
    }

    public String getUniqueUUID() {
        return this.uniqueUUID;
    }

    @NonNull
    @Override
    public String toString() {
        return "MinecraftAccount{" +
                "username='" + username + '\'' +
                ", accountType=" + accountType +
                '}';
    }
}
