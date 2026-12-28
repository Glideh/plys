import React from 'react';
import {vault} from 'plys-vault';
import {AppRegistry} from 'react-native';
import {App} from './src/App';
import {PlysApi} from './src/data/PlysApi';
import {VaultSessionStore} from './src/data/sessionStore';
import {name as appName} from './app.json';

const api = new PlysApi(new VaultSessionStore(vault));

AppRegistry.registerComponent(appName, () => () => <App api={api} />);
