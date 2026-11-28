package it.unibg.kranki.db.firebase;

import java.util.Optional;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.port.AuthGateway;

public class FirebaseAuthGateway implements AuthGateway{

    @Override
    public void register(String email, String password) throws AuthException {
        // TODO Auto-generated method stub
        
    }

    @Override
    public void login(String email, String password) throws AuthException {
        // TODO Auto-generated method stub
        
    }

    @Override
    public void logout() {
        // TODO Auto-generated method stub
        // chiama clearActiveUid() di LocalConfig
    }

    @Override
    public Optional<String> restoreSession() throws AuthException {
        // TODO Auto-generated method stub
        
        // chiamerà il metodo per settare l'active uid e l'activeUidDir di LocalConfig
        return Optional.empty();
    }
    
}
